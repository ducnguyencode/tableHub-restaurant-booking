package com.services.booking;

import com.dto.booking.BookingDtos.CreateReservationRequest;
import com.dto.booking.BookingDtos.ReservationResponse;
import com.dto.booking.BookingDtos.ReservationSummaryResponse;
import com.entities.DiningTable;
import com.entities.Promotion;
import com.entities.Reservation;
import com.entities.ReservationStatusHistory;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.User;
import com.repositories.booking.BookingDiningTableRepository;
import com.repositories.booking.BookingPromotionRepository;
import com.repositories.booking.BookingRestaurantRepository;
import com.repositories.booking.BookingUserRepository;
import com.repositories.booking.ReservationRepository;
import com.repositories.booking.ReservationStatusHistoryRepository;
import com.repositories.booking.ReservationTableRepository;
import com.services.booking.BookingPolicyHelper.DaySchedule;
import com.services.booking.BookingPolicyHelper.DepositEvaluation;
import com.services.booking.port.BookingActorPort;
import com.services.booking.port.BookingException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Core Online Booking Engine (P2-T3): enforces guardrails E01-E05, E07-E12, E16, E22
 * with READ_COMMITTED pessimistic write locking and deadlock-free table ordering.
 */
@Service
public class OnlineBookingService {

    public static final int MAX_ACTIVE_UPCOMING_RESERVATIONS = 3;
    private static final int MAX_NEARBY_SUGGESTIONS = 4;
    private static final int MAX_COMBINATION_RETRIES = 3;
    private static final String BOOKING_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final DateTimeFormatter CODE_DATE_FMT = DateTimeFormatter.BASIC_ISO_DATE;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final BookingRestaurantRepository restaurantRepository;
    private final BookingUserRepository userRepository;
    private final BookingDiningTableRepository tableRepository;
    private final BookingPromotionRepository promotionRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationTableRepository reservationTableRepository;
    private final ReservationStatusHistoryRepository historyRepository;
    private final BookingPolicyHelper policyHelper;
    private final AvailabilityService availabilityService;
    private final BookingActorPort actorPort;
    private final Clock clock;

    public OnlineBookingService(
            BookingRestaurantRepository restaurantRepository,
            BookingUserRepository userRepository,
            BookingDiningTableRepository tableRepository,
            BookingPromotionRepository promotionRepository,
            ReservationRepository reservationRepository,
            ReservationTableRepository reservationTableRepository,
            ReservationStatusHistoryRepository historyRepository,
            BookingPolicyHelper policyHelper,
            AvailabilityService availabilityService,
            BookingActorPort actorPort,
            Clock clock
    ) {
        this.restaurantRepository = restaurantRepository;
        this.userRepository = userRepository;
        this.tableRepository = tableRepository;
        this.promotionRepository = promotionRepository;
        this.reservationRepository = reservationRepository;
        this.reservationTableRepository = reservationTableRepository;
        this.historyRepository = historyRepository;
        this.policyHelper = policyHelper;
        this.availabilityService = availabilityService;
        this.actorPort = actorPort;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse createOnlineReservation(CreateReservationRequest req) {
        Long customerId = actorPort.getCurrentUserId();
        ZonedDateTime nowVn = ZonedDateTime.now(clock).withZoneSameInstant(BookingTime.VN_ZONE);
        Instant nowInstant = nowVn.toInstant();
        Instant nowPlus15 = nowInstant.plusSeconds(BookingPolicyHelper.OVERSTAY_BUFFER_MINUTES * 60L);
        Date nowDate = Date.from(nowInstant);
        Date nowPlus15Date = Date.from(nowPlus15);

        // 1. Validate restaurant is ACTIVE.
        Restaurant restaurant = restaurantRepository.findById(req.restaurantId())
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", "Restaurant not found"));
        if (!"ACTIVE".equalsIgnoreCase(restaurant.getStatus())) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "RESTAURANT_NOT_ACTIVE",
                    "Restaurant is not currently accepting online reservations"
            );
        }

        // 2. Normalize requested start time to Asia/Ho_Chi_Minh (+07:00) and enforce E01, E02, E03, E07.
        ZonedDateTime startVn = BookingTime.toVnZonedDateTime(req.startsAt());
        validateSlotAlignment(startVn, restaurant.getSlotStepMinutes());
        validateAdvanceWindow(startVn, nowVn, restaurant);

        ZonedDateTime endVn = startVn.plusMinutes(restaurant.getEstimatedTurnMinutes());
        Date reqStartDate = BookingTime.toDate(startVn);
        Date reqEndDate = BookingTime.toDate(endVn);

        // 3. Validate operating shifts (SPECIAL_SCHEDULES -> OPENING_HOURS) and E04, E05.
        DaySchedule daySchedule = policyHelper.resolveDaySchedule(restaurant.getId(), startVn.toLocalDate());
        if (daySchedule.closed()) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "RESTAURANT_CLOSED_ON_DATE",
                    "Restaurant is closed on " + startVn.toLocalDate()
            );
        }
        if (!policyHelper.fitsWithinSingleShift(startVn, endVn, daySchedule.shifts())) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "OUTSIDE_OPENING_SHIFT",
                    "Requested time and dining duration (" + restaurant.getEstimatedTurnMinutes()
                            + " minutes) must fit entirely within one operating shift"
            );
        }

        // 4. Lock customer row to serialize concurrent submissions by the same user (E11, E30).
        User customer = userRepository.findByIdForUpdate(customerId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Customer account not found"));
        if (!"ACTIVE".equalsIgnoreCase(customer.getStatus())) {
            throw new BookingException(
                    HttpStatus.FORBIDDEN, "ACCOUNT_LOCKED", "Account is locked and cannot create reservations");
        }

        enforceCustomerAntiSpam(customer.getId(), reqStartDate, reqEndDate, nowDate);

        // 5. Validate optional promotion belongs to the same restaurant and matches the slot.
        Promotion promotion = validateOptionalPromotion(
                req.promotionId(), restaurant.getId(), startVn, req.guestCount());

        // 6. Allocate table(s) using PESSIMISTIC_WRITE locks in READ_COMMITTED (E08, E09, E10).
        List<DiningTable> allocatedTables = allocateTablesWithPessimisticLock(
                restaurant, req.guestCount(), startVn, reqStartDate, reqEndDate, nowDate, nowPlus15Date);

        // 7. Apply no-show trust policy (E12) & deposit / confirmation rules.
        if (customer.getNoShowCount30d() >= BookingPolicyHelper.NO_SHOW_FORCE_DEPOSIT_THRESHOLD
                && !customer.isForceDepositFlag()) {
            customer.setForceDepositFlag(true);
            userRepository.save(customer);
        }

        DepositEvaluation depositEval = policyHelper.evaluateDeposit(
                restaurant, daySchedule.specialSchedule(), customer, req.guestCount(), false);

        String initialStatus;
        Date paymentExpiresAt = null;
        Date approvalExpiresAt = null;

        if (depositEval.depositRequired()) {
            initialStatus = "PENDING_PAYMENT";
            paymentExpiresAt = Date.from(nowInstant.plusSeconds(BookingPolicyHelper.PAYMENT_HOLD_MINUTES * 60L));
        } else if ("MANUAL".equalsIgnoreCase(restaurant.getConfirmationMode())) {
            initialStatus = "PENDING_APPROVAL";
            Instant maxApproval = nowInstant.plusSeconds(BookingPolicyHelper.MANUAL_APPROVAL_TIMEOUT_HOURS * 3600L);
            Instant startInstant = startVn.toInstant();
            approvalExpiresAt = Date.from(maxApproval.isBefore(startInstant) ? maxApproval : startInstant);
        } else {
            initialStatus = "CONFIRMED";
        }

        // 8. Persist reservation, table allocations, and audit history atomically.
        Reservation reservation = new Reservation();
        reservation.setBookingCode(generateBookingCode(startVn.toLocalDate()));
        reservation.setQrToken(generateQrToken());
        reservation.setUser(customer);
        reservation.setRestaurant(restaurant);
        reservation.setPromotion(promotion);
        reservation.setSource("ONLINE");
        reservation.setContactName(req.contactName().trim());
        reservation.setContactPhone(req.contactPhone().trim());
        reservation.setGuestCount(req.guestCount());
        reservation.setStartsAt(reqStartDate);
        reservation.setEndsAt(reqEndDate);
        reservation.setStatus(initialStatus);
        reservation.setDepositRequiredAmount(depositEval.depositAmount());
        reservation.setPaymentExpiresAt(paymentExpiresAt);
        reservation.setApprovalExpiresAt(approvalExpiresAt);
        reservation.setPreorderTotalEstimate(0L);
        reservation.setNote(req.note() != null ? req.note().trim() : null);
        reservation.setCreatedAt(nowDate);
        reservation.setUpdatedAt(nowDate);

        Reservation savedReservation = reservationRepository.save(reservation);

        List<ReservationTable> savedAllocations = new ArrayList<>(allocatedTables.size());
        for (DiningTable table : allocatedTables) {
            ReservationTable rt = new ReservationTable();
            rt.setRestaurantId(restaurant.getId());
            rt.setReservation(savedReservation);
            rt.setDiningTable(table);
            rt.setAssignedBy(null); // Assigned automatically by the booking engine.
            savedAllocations.add(reservationTableRepository.save(rt));
        }

        ReservationStatusHistory history = new ReservationStatusHistory();
        history.setReservation(savedReservation);
        history.setUser(customer);
        history.setActorType("CUSTOMER");
        history.setFromStatus(null);
        history.setToStatus(initialStatus);
        history.setReason("Online reservation created");
        history.setChangedAt(nowDate);
        historyRepository.save(history);

        return ReservationResponse.from(savedReservation, savedAllocations, true);
    }

    @Transactional(readOnly = true)
    public List<ReservationSummaryResponse> listMyReservations() {
        Long customerId = actorPort.getCurrentUserId();
        return reservationRepository.findByCustomerIdWithRestaurantOrderByStartsAtDesc(customerId)
                .stream()
                .map(ReservationSummaryResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ReservationResponse getMyReservation(Long reservationId) {
        Long customerId = actorPort.getCurrentUserId();
        Reservation reservation = reservationRepository
                .findByIdAndCustomerIdWithRestaurant(reservationId, customerId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND", "Reservation not found"));

        List<ReservationTable> tables = reservationTableRepository.findByReservationIdWithTable(reservation.getId());
        return ReservationResponse.from(reservation, tables, true);
    }

    private void validateSlotAlignment(ZonedDateTime startVn, int slotStepMinutes) {
        if (startVn.getSecond() != 0 || startVn.getNano() != 0 || (startVn.getMinute() % slotStepMinutes) != 0) {
            throw new BookingException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_SLOT_ALIGNMENT",
                    "Reservation start time must align to " + slotStepMinutes
                            + "-minute intervals with zero seconds (e.g., :00, :" + slotStepMinutes + ")"
            );
        }
    }

    private void validateAdvanceWindow(ZonedDateTime startVn, ZonedDateTime nowVn, Restaurant restaurant) {
        ZonedDateTime earliestAllowed = nowVn.plusMinutes(restaurant.getMinAdvanceMinutes());
        if (startVn.isBefore(earliestAllowed)) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "BOOKING_TOO_SOON",
                    "Online reservations must be made at least " + restaurant.getMinAdvanceMinutes()
                            + " minutes in advance"
            );
        }
        ZonedDateTime latestAllowed = nowVn.plusDays(restaurant.getMaxAdvanceDays());
        if (startVn.isAfter(latestAllowed)) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "BOOKING_TOO_FAR_IN_ADVANCE",
                    "Online reservations cannot exceed " + restaurant.getMaxAdvanceDays() + " days in advance"
            );
        }
    }

    private void enforceCustomerAntiSpam(Long customerId, Date reqStart, Date reqEnd, Date now) {
        long activeUpcoming = reservationRepository.countActiveUpcomingByCustomerId(customerId, now);
        if (activeUpcoming >= MAX_ACTIVE_UPCOMING_RESERVATIONS) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "MAX_ACTIVE_RESERVATIONS_REACHED",
                    "You can hold at most " + MAX_ACTIVE_UPCOMING_RESERVATIONS
                            + " upcoming pending or confirmed reservations at the same time"
            );
        }
        if (reservationRepository.existsOverlappingActiveByCustomerId(customerId, reqStart, reqEnd, now)) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "OVERLAPPING_CUSTOMER_RESERVATION",
                    "You already have another active reservation overlapping this time window"
            );
        }
    }

    private Promotion validateOptionalPromotion(
            Long promotionId,
            Long restaurantId,
            ZonedDateTime startVn,
            int guestCount
    ) {
        if (promotionId == null) {
            return null;
        }
        Promotion promotion = promotionRepository.findByIdAndRestaurantId(promotionId, restaurantId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "PROMOTION_NOT_FOUND", "Promotion not found for this restaurant"));

        if (!policyHelper.isPromotionApplicable(promotion, startVn.toLocalDate(), startVn.toLocalTime(), guestCount)) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "PROMOTION_NOT_APPLICABLE",
                    "Selected promotion is not valid for the requested date, time, or party size"
            );
        }
        return promotion;
    }

    private List<DiningTable> allocateTablesWithPessimisticLock(
            Restaurant restaurant,
            int guestCount,
            ZonedDateTime startVn,
            Date reqStart,
            Date reqEnd,
            Date now,
            Date nowPlus15
    ) {
        Long restaurantId = restaurant.getId();

        // Step A: Try single optimal table (min_party_size <= guest_count <= capacity, capacity ASC, id ASC).
        List<DiningTable> singleCandidates = tableRepository.findSingleTableCandidates(restaurantId, guestCount);
        for (DiningTable candidate : singleCandidates) {
            DiningTable locked = tableRepository
                    .findActiveByIdAndRestaurantIdForUpdate(candidate.getId(), restaurantId)
                    .orElse(null);
            if (locked == null || locked.getMinPartySize() > guestCount || locked.getCapacity() < guestCount) {
                continue;
            }
            boolean conflict = reservationRepository.existsActiveConflictForTables(
                    restaurantId, List.of(locked.getId()), reqStart, reqEnd, now, nowPlus15);
            if (!conflict) {
                return List.of(locked);
            }
        }

        // Step B: Fallback to combining >= 2 combinable tables in the same area (sorted IDs ascending -> E09).
        for (int attempt = 0; attempt < MAX_COMBINATION_RETRIES; attempt++) {
            List<DiningTable> allActiveTables =
                    tableRepository.findByRestaurantIdAndIsActiveTrueOrderByCapacityAscIdAsc(restaurantId);
            List<ReservationTable> overlappingAllocations = reservationRepository.findActiveAllocationsInWindow(
                    restaurantId, reqStart, reqEnd, now, nowPlus15);

            Map<Long, List<ReservationTable>> byTable = new HashMap<>();
            for (ReservationTable rt : overlappingAllocations) {
                byTable.computeIfAbsent(rt.getDiningTable().getId(), k -> new ArrayList<>()).add(rt);
            }

            List<DiningTable> freeTables = allActiveTables.stream()
                    .filter(t -> !policyHelper.isTableBusy(
                            byTable.get(t.getId()),
                            reqStart.toInstant(),
                            reqEnd.toInstant(),
                            now.toInstant(),
                            nowPlus15.toInstant()))
                    .toList();

            List<DiningTable> bestGroup = policyHelper.findBestCombinableTables(freeTables, guestCount);
            if (bestGroup.isEmpty()) {
                break;
            }

            List<Long> sortedIds = bestGroup.stream()
                    .map(DiningTable::getId)
                    .sorted(Comparator.naturalOrder())
                    .toList();

            // Lock all chosen tables in strictly ascending ID order to prevent deadlocks (E09).
            List<DiningTable> lockedGroup =
                    tableRepository.findActiveByRestaurantIdAndIdInForUpdateOrderByIdAsc(restaurantId, sortedIds);
            if (lockedGroup.size() != sortedIds.size()) {
                continue;
            }

            boolean conflict = reservationRepository.existsActiveConflictForTables(
                    restaurantId, sortedIds, reqStart, reqEnd, now, nowPlus15);
            if (!conflict) {
                return lockedGroup;
            }
        }

        List<OffsetDateTime> suggestions = availabilityService.findNearbyAvailableSlots(
                restaurant, startVn, guestCount, MAX_NEARBY_SUGGESTIONS);
        throw new BookingException(
                HttpStatus.CONFLICT,
                "NO_TABLE_AVAILABLE",
                "No suitable table is available for " + guestCount + " guest(s) at the requested time",
                suggestions
        );
    }

    private String generateBookingCode(LocalDate date) {
        StringBuilder suffix = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            suffix.append(BOOKING_CODE_ALPHABET.charAt(SECURE_RANDOM.nextInt(BOOKING_CODE_ALPHABET.length())));
        }
        return "TH-" + date.format(CODE_DATE_FMT) + "-" + suffix;
    }

    private String generateQrToken() {
        byte[] bytes = new byte[24]; // 192 bits of cryptographic entropy (E22).
        SECURE_RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
