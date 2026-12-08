package com.services.booking;

import com.dto.booking.BookingDtos.ApplicablePromotionSummary;
import com.dto.booking.BookingDtos.AvailabilityResponse;
import com.dto.booking.BookingDtos.SlotAvailability;
import com.entities.DiningTable;
import com.entities.Promotion;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.SpecialSchedule;
import com.entities.User;
import com.repositories.booking.BookingDiningTableRepository;
import com.repositories.booking.BookingPromotionRepository;
import com.repositories.booking.BookingRestaurantRepository;
import com.repositories.booking.BookingUserRepository;
import com.repositories.booking.ReservationRepository;
import com.services.booking.BookingPolicyHelper.DaySchedule;
import com.services.booking.BookingPolicyHelper.DepositEvaluation;
import com.services.booking.BookingPolicyHelper.TimeWindow;
import com.services.booking.port.BookingActorPort;
import com.services.booking.port.BookingException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Computes valid booking time slots, real-time table availability, expected deposit,
 * and applicable promotions for a restaurant on a given date (P2-T3).
 */
@Service
public class AvailabilityService {

    private final BookingRestaurantRepository restaurantRepository;
    private final BookingDiningTableRepository tableRepository;
    private final BookingPromotionRepository promotionRepository;
    private final BookingUserRepository userRepository;
    private final ReservationRepository reservationRepository;
    private final BookingPolicyHelper policyHelper;
    private final BookingActorPort actorPort;
    private final Clock clock;

    public AvailabilityService(
            BookingRestaurantRepository restaurantRepository,
            BookingDiningTableRepository tableRepository,
            BookingPromotionRepository promotionRepository,
            BookingUserRepository userRepository,
            ReservationRepository reservationRepository,
            BookingPolicyHelper policyHelper,
            BookingActorPort actorPort,
            Clock clock
    ) {
        this.restaurantRepository = restaurantRepository;
        this.tableRepository = tableRepository;
        this.promotionRepository = promotionRepository;
        this.userRepository = userRepository;
        this.reservationRepository = reservationRepository;
        this.policyHelper = policyHelper;
        this.actorPort = actorPort;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AvailabilityResponse getAvailability(Long restaurantId, LocalDate date, int guestCount) {
        if (guestCount < 1) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "INVALID_GUEST_COUNT", "Guest count must be at least 1");
        }

        Restaurant restaurant = restaurantRepository.findById(restaurantId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", "Restaurant not found"));

        if (!"ACTIVE".equalsIgnoreCase(restaurant.getStatus())) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "RESTAURANT_NOT_ACTIVE",
                    "Restaurant is not currently accepting online reservations"
            );
        }

        ZonedDateTime nowVn = ZonedDateTime.now(clock).withZoneSameInstant(BookingTime.VN_ZONE);
        LocalDate todayVn = nowVn.toLocalDate();
        if (date.isBefore(todayVn)) {
            throw new BookingException(
                    HttpStatus.BAD_REQUEST, "DATE_IN_PAST", "Cannot check availability for a past date");
        }
        if (date.isAfter(todayVn.plusDays(restaurant.getMaxAdvanceDays()))) {
            throw new BookingException(
                    HttpStatus.BAD_REQUEST,
                    "DATE_BEYOND_MAX_ADVANCE",
                    "Reservations can only be made up to " + restaurant.getMaxAdvanceDays() + " days in advance"
            );
        }

        User optionalCustomer = actorPort.getOptionalCurrentUserId()
                .flatMap(userRepository::findById)
                .orElse(null);

        DaySchedule daySchedule = policyHelper.resolveDaySchedule(restaurantId, date);
        SpecialSchedule special = daySchedule.specialSchedule();
        boolean showTurnNote = restaurant.isShowTurnLimitNote();
        String turnNote = showTurnNote
                ? "Dining duration is limited to " + restaurant.getEstimatedTurnMinutes() + " minutes."
                : null;

        if (daySchedule.closed() || daySchedule.shifts().isEmpty()) {
            return new AvailabilityResponse(
                    restaurant.getId(),
                    restaurant.getName(),
                    date,
                    guestCount,
                    restaurant.getSlotStepMinutes(),
                    showTurnNote,
                    turnNote,
                    true,
                    special != null ? special.getNote() : null,
                    special != null && special.isForceDeposit(),
                    List.of()
            );
        }

        List<DiningTable> activeTables =
                tableRepository.findByRestaurantIdAndIsActiveTrueOrderByCapacityAscIdAsc(restaurantId);
        List<Promotion> activePromotions = promotionRepository.findByRestaurantIdAndIsActiveTrue(restaurantId);

        Map<Long, List<ReservationTable>> allocationsByTable = loadDayAllocations(restaurantId, date, nowVn.toInstant());
        DepositEvaluation depositEval = policyHelper.evaluateDeposit(
                restaurant, special, optionalCustomer, guestCount, false);

        List<SlotAvailability> slots = buildSlotsForDay(
                restaurant,
                date,
                guestCount,
                daySchedule,
                activeTables,
                allocationsByTable,
                activePromotions,
                depositEval,
                nowVn
        );

        return new AvailabilityResponse(
                restaurant.getId(),
                restaurant.getName(),
                date,
                guestCount,
                restaurant.getSlotStepMinutes(),
                showTurnNote,
                turnNote,
                false,
                special != null ? special.getNote() : null,
                special != null && special.isForceDeposit(),
                slots
        );
    }

    /**
     * Finds up to {@code maxSuggestions} nearby available slots on the same date (used on E08 conflicts).
     */
    @Transactional(readOnly = true)
    public List<OffsetDateTime> findNearbyAvailableSlots(
            Restaurant restaurant,
            ZonedDateTime requestedStartVn,
            int guestCount,
            int maxSuggestions
    ) {
        LocalDate date = requestedStartVn.toLocalDate();
        DaySchedule daySchedule = policyHelper.resolveDaySchedule(restaurant.getId(), date);
        if (daySchedule.closed() || daySchedule.shifts().isEmpty()) {
            return List.of();
        }

        ZonedDateTime nowVn = ZonedDateTime.now(clock).withZoneSameInstant(BookingTime.VN_ZONE);
        List<DiningTable> activeTables =
                tableRepository.findByRestaurantIdAndIsActiveTrueOrderByCapacityAscIdAsc(restaurant.getId());
        if (activeTables.isEmpty()) {
            return List.of();
        }

        Map<Long, List<ReservationTable>> allocationsByTable =
                loadDayAllocations(restaurant.getId(), date, nowVn.toInstant());
        DepositEvaluation dummyDeposit = new DepositEvaluation(false, 0L, "AUTO");

        List<SlotAvailability> allSlots = buildSlotsForDay(
                restaurant,
                date,
                guestCount,
                daySchedule,
                activeTables,
                allocationsByTable,
                List.of(),
                dummyDeposit,
                nowVn
        );

        Instant requestedInstant = requestedStartVn.toInstant();
        return allSlots.stream()
                .filter(SlotAvailability::available)
                .filter(slot -> !slot.startsAt().toInstant().equals(requestedInstant))
                .sorted(Comparator
                        .comparingLong((SlotAvailability s) ->
                                Math.abs(s.startsAt().toInstant().toEpochMilli() - requestedInstant.toEpochMilli()))
                        .thenComparing(SlotAvailability::startsAt))
                .limit(maxSuggestions)
                .map(SlotAvailability::startsAt)
                .toList();
    }

    private Map<Long, List<ReservationTable>> loadDayAllocations(
            Long restaurantId,
            LocalDate date,
            Instant now
    ) {
        Instant windowStart = date.atStartOfDay(BookingTime.VN_ZONE).toInstant();
        Instant windowEnd = date.plusDays(1).atStartOfDay(BookingTime.VN_ZONE).toInstant();
        Instant nowPlus15 = now.plusSeconds(BookingPolicyHelper.OVERSTAY_BUFFER_MINUTES * 60L);

        List<ReservationTable> allocations = reservationRepository.findActiveAllocationsInWindow(
                restaurantId,
                Date.from(windowStart),
                Date.from(windowEnd),
                Date.from(now),
                Date.from(nowPlus15)
        );

        Map<Long, List<ReservationTable>> map = new HashMap<>();
        for (ReservationTable rt : allocations) {
            map.computeIfAbsent(rt.getDiningTable().getId(), k -> new ArrayList<>()).add(rt);
        }
        return map;
    }

    private List<SlotAvailability> buildSlotsForDay(
            Restaurant restaurant,
            LocalDate date,
            int guestCount,
            DaySchedule daySchedule,
            List<DiningTable> activeTables,
            Map<Long, List<ReservationTable>> allocationsByTable,
            List<Promotion> activePromotions,
            DepositEvaluation depositEval,
            ZonedDateTime nowVn
    ) {
        int step = restaurant.getSlotStepMinutes();
        int turnMinutes = restaurant.getEstimatedTurnMinutes();
        ZonedDateTime earliestAllowed = nowVn.plusMinutes(restaurant.getMinAdvanceMinutes());
        ZonedDateTime latestAllowed = nowVn.plusDays(restaurant.getMaxAdvanceDays());
        Instant nowInstant = nowVn.toInstant();
        Instant nowPlus15 = nowInstant.plusSeconds(BookingPolicyHelper.OVERSTAY_BUFFER_MINUTES * 60L);

        List<SlotAvailability> results = new ArrayList<>();

        for (TimeWindow shift : daySchedule.shifts()) {
            LocalTime cursor = alignUpToStep(shift.opensAt(), step);
            while (cursor != null && cursor.isBefore(shift.closesAt())) {
                ZonedDateTime slotStartVn = ZonedDateTime.of(date, cursor, BookingTime.VN_ZONE);
                ZonedDateTime slotEndVn = slotStartVn.plusMinutes(turnMinutes);

                // Stop generating slots for this shift once the turn duration exceeds shift closing time (E04).
                if (!policyHelper.fitsWithinSingleShift(slotStartVn, slotEndVn, List.of(shift))) {
                    break;
                }

                String unavailableReason = null;
                boolean available = true;

                if (slotStartVn.isBefore(earliestAllowed)) {
                    available = false;
                    unavailableReason = "TOO_SOON";
                } else if (slotStartVn.isAfter(latestAllowed)) {
                    available = false;
                    unavailableReason = "BEYOND_MAX_ADVANCE";
                } else if (!hasAvailableTableForSlot(
                        activeTables, allocationsByTable, guestCount,
                        slotStartVn.toInstant(), slotEndVn.toInstant(), nowInstant, nowPlus15)) {
                    available = false;
                    unavailableReason = "NO_TABLE_AVAILABLE";
                }

                final LocalTime slotLocalTime = cursor;
                List<ApplicablePromotionSummary> matchingPromos = activePromotions.stream()
                        .filter(p -> policyHelper.isPromotionApplicable(p, date, slotLocalTime, guestCount))
                        .map(ApplicablePromotionSummary::from)
                        .toList();

                results.add(new SlotAvailability(
                        slotStartVn.toOffsetDateTime(),
                        available,
                        unavailableReason,
                        depositEval.depositRequired(),
                        depositEval.depositAmount(),
                        depositEval.effectiveConfirmationMode(),
                        matchingPromos
                ));

                LocalTime nextCursor = cursor.plusMinutes(step);
                // Guard against midnight wrap-around when adding minutes near 23:59.
                if (!nextCursor.isAfter(cursor)) {
                    break;
                }
                cursor = nextCursor;
            }
        }
        return results;
    }

    private boolean hasAvailableTableForSlot(
            List<DiningTable> activeTables,
            Map<Long, List<ReservationTable>> allocationsByTable,
            int guestCount,
            Instant reqStart,
            Instant reqEnd,
            Instant now,
            Instant nowPlus15
    ) {
        List<DiningTable> freeTables = new ArrayList<>();
        for (DiningTable table : activeTables) {
            boolean busy = policyHelper.isTableBusy(
                    allocationsByTable.get(table.getId()), reqStart, reqEnd, now, nowPlus15);
            if (!busy) {
                if (table.getMinPartySize() <= guestCount && guestCount <= table.getCapacity()) {
                    return true;
                }
                freeTables.add(table);
            }
        }
        return !policyHelper.findBestCombinableTables(freeTables, guestCount).isEmpty();
    }

    private LocalTime alignUpToStep(LocalTime time, int stepMinutes) {
        int totalMinutes = time.getHour() * 60 + time.getMinute();
        if (time.getSecond() > 0 || time.getNano() > 0) {
            totalMinutes += 1;
        }
        int remainder = totalMinutes % stepMinutes;
        if (remainder != 0) {
            totalMinutes += (stepMinutes - remainder);
        }
        if (totalMinutes >= 24 * 60) {
            return null;
        }
        return LocalTime.of(totalMinutes / 60, totalMinutes % 60);
    }
}
