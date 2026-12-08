package com.services.booking;

import com.entities.DiningTable;
import com.entities.OpeningHour;
import com.entities.Promotion;
import com.entities.Reservation;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.SpecialSchedule;
import com.entities.User;
import com.repositories.operations.OpeningHourRepository;
import com.repositories.operations.SpecialScheduleRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Shared business-policy rules for schedule resolution, active occupancy,
 * combinable table selection, promotion eligibility, and deposit evaluation.
 */
@Component
public class BookingPolicyHelper {

    public static final int NO_SHOW_FORCE_DEPOSIT_THRESHOLD = 3;
    public static final long DEFAULT_FORCED_DEPOSIT_PER_GUEST = 50_000L;
    public static final int PAYMENT_HOLD_MINUTES = 15;
    public static final int OVERSTAY_BUFFER_MINUTES = 15;
    public static final int MANUAL_APPROVAL_TIMEOUT_HOURS = 2;

    private final OpeningHourRepository openingHourRepository;
    private final SpecialScheduleRepository specialScheduleRepository;

    public BookingPolicyHelper(
            OpeningHourRepository openingHourRepository,
            SpecialScheduleRepository specialScheduleRepository
    ) {
        this.openingHourRepository = openingHourRepository;
        this.specialScheduleRepository = specialScheduleRepository;
    }

    public record TimeWindow(LocalTime opensAt, LocalTime closesAt) {
    }

    public record DaySchedule(
            boolean closed,
            List<TimeWindow> shifts,
            SpecialSchedule specialSchedule
    ) {
    }

    public record DepositEvaluation(
            boolean depositRequired,
            long depositAmount,
            String effectiveConfirmationMode
    ) {
    }

    /**
     * Resolves operating shifts for a date: SPECIAL_SCHEDULES always takes precedence
     * over regular OPENING_HOURS (Rule 2.2 / E05).
     */
    public DaySchedule resolveDaySchedule(Long restaurantId, LocalDate date) {
        Date sqlDate = java.sql.Date.valueOf(date);
        Optional<SpecialSchedule> specialOpt =
                specialScheduleRepository.findByRestaurantIdAndSpecificDate(restaurantId, sqlDate);

        if (specialOpt.isPresent()) {
            SpecialSchedule special = specialOpt.get();
            if (special.isIsClosed()) {
                return new DaySchedule(true, List.of(), special);
            }
            if (special.getOpensAt() != null && special.getClosesAt() != null) {
                LocalTime open = BookingTime.toLocalTime(special.getOpensAt());
                LocalTime close = BookingTime.toLocalTime(special.getClosesAt());
                if (open.isBefore(close)) {
                    return new DaySchedule(false, List.of(new TimeWindow(open, close)), special);
                }
            }
            // Special schedule exists (e.g., holiday force_deposit) without custom hours -> use regular shifts.
            List<TimeWindow> regularShifts = loadRegularShifts(restaurantId, date);
            return new DaySchedule(regularShifts.isEmpty(), regularShifts, special);
        }

        List<TimeWindow> regularShifts = loadRegularShifts(restaurantId, date);
        return new DaySchedule(regularShifts.isEmpty(), regularShifts, null);
    }

    private List<TimeWindow> loadRegularShifts(Long restaurantId, LocalDate date) {
        int dayOfWeek = date.getDayOfWeek().getValue(); // 1 = Monday .. 7 = Sunday
        List<OpeningHour> hours = openingHourRepository
                .findByRestaurantIdAndDayOfWeekOrderByOpensAtAsc(restaurantId, dayOfWeek);
        List<TimeWindow> windows = new ArrayList<>(hours.size());
        for (OpeningHour hour : hours) {
            LocalTime open = BookingTime.toLocalTime(hour.getOpensAt());
            LocalTime close = BookingTime.toLocalTime(hour.getClosesAt());
            if (open != null && close != null && open.isBefore(close)) {
                windows.add(new TimeWindow(open, close));
            }
        }
        return windows;
    }

    /**
     * Ensures [startVn, endVn] stays completely within a single valid shift on the same day (E04).
     */
    public boolean fitsWithinSingleShift(
            ZonedDateTime startVn,
            ZonedDateTime endVn,
            List<TimeWindow> shifts
    ) {
        if (shifts == null || shifts.isEmpty()) {
            return false;
        }
        if (!startVn.toLocalDate().equals(endVn.toLocalDate())) {
            return false;
        }
        LocalTime startTime = startVn.toLocalTime();
        LocalTime endTime = endVn.toLocalTime();
        for (TimeWindow shift : shifts) {
            if (!startTime.isBefore(shift.opensAt()) && !endTime.isAfter(shift.closesAt())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Evaluates deposit requirement and amount according to restaurant policy,
     * holiday overrides (SPECIAL_SCHEDULES.force_deposit), and customer no-show trust policy (E12).
     */
    public DepositEvaluation evaluateDeposit(
            Restaurant restaurant,
            SpecialSchedule specialSchedule,
            User customer,
            int guestCount,
            boolean hasPreorderItems
    ) {
        return evaluateDeposit(restaurant, specialSchedule, customer, guestCount, hasPreorderItems ? 1L : 0L, hasPreorderItems);
    }

    public DepositEvaluation evaluateDeposit(
            Restaurant restaurant,
            SpecialSchedule specialSchedule,
            User customer,
            int guestCount,
            long preorderTotalEstimate,
            boolean hasPreorderItems
    ) {
        boolean holidayForceDeposit = specialSchedule != null && specialSchedule.isForceDeposit();
        boolean customerForceDeposit = customer != null
                && (customer.isForceDepositFlag() || customer.getNoShowCount30d() >= NO_SHOW_FORCE_DEPOSIT_THRESHOLD);

        boolean policyRequiresDeposit = switch (normalizeUpper(restaurant.getDepositPolicy())) {
            case "ALWAYS" -> true;
            case "LARGE_PARTY" -> restaurant.getDepositMinGuests() != null
                    && guestCount >= restaurant.getDepositMinGuests();
            case "PREORDER_ONLY" -> hasPreorderItems;
            default -> false;
        };

        boolean depositRequired = holidayForceDeposit || customerForceDeposit || policyRequiresDeposit;
        if (!depositRequired) {
            String mode = "MANUAL".equalsIgnoreCase(restaurant.getConfirmationMode()) ? "MANUAL" : "AUTO";
            return new DepositEvaluation(false, 0L, mode);
        }

        long amount = calculateDepositAmount(restaurant, specialSchedule, guestCount, preorderTotalEstimate);
        if (amount <= 0L) {
            // Forced deposit (holiday or repeat no-show) on a restaurant without configured deposit amount.
            amount = DEFAULT_FORCED_DEPOSIT_PER_GUEST * guestCount;
        }
        return new DepositEvaluation(true, amount, "DEPOSIT");
    }

    private long calculateDepositAmount(
            Restaurant restaurant,
            SpecialSchedule specialSchedule,
            int guestCount,
            long preorderTotalEstimate
    ) {
        if (specialSchedule != null
                && specialSchedule.isForceDeposit()
                && specialSchedule.getDepositOverridePerGuest() != null
                && specialSchedule.getDepositOverridePerGuest() > 0L) {
            return specialSchedule.getDepositOverridePerGuest() * guestCount;
        }

        Long depositValue = restaurant.getDepositValue();
        if (depositValue == null || depositValue <= 0L) {
            return 0L;
        }
        return switch (normalizeUpper(restaurant.getDepositAmountType())) {
            case "FIXED_ORDER" -> depositValue;
            case "PER_GUEST" -> depositValue * guestCount;
            case "PREORDER_PERCENT" -> preorderTotalEstimate > 0L
                    ? Math.round((preorderTotalEstimate * depositValue) / 100.0)
                    : 0L;
            default -> 0L;
        };
    }

    /**
     * Checks whether a promotion applies to the requested date, arrival time, and party size.
     */
    public boolean isPromotionApplicable(
            Promotion promotion,
            LocalDate date,
            LocalTime time,
            int guestCount
    ) {
        if (promotion == null || !promotion.isIsActive()) {
            return false;
        }
        if (promotion.getMinGuests() != null && guestCount < promotion.getMinGuests()) {
            return false;
        }
        LocalDate validFrom = BookingTime.toLocalDate(promotion.getValidFrom());
        if (validFrom != null && date.isBefore(validFrom)) {
            return false;
        }
        LocalDate validUntil = BookingTime.toLocalDate(promotion.getValidUntil());
        if (validUntil != null && date.isAfter(validUntil)) {
            return false;
        }
        if (promotion.getApplicableDays() != null && !promotion.getApplicableDays().isBlank()) {
            String targetDay = String.valueOf(date.getDayOfWeek().getValue());
            Set<String> allowedDays = Arrays.stream(promotion.getApplicableDays().split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toSet());
            if (!allowedDays.contains(targetDay)) {
                return false;
            }
        }
        LocalTime startTime = BookingTime.toLocalTime(promotion.getStartTime());
        if (startTime != null && time.isBefore(startTime)) {
            return false;
        }
        LocalTime endTime = BookingTime.toLocalTime(promotion.getEndTime());
        if (endTime != null && time.isAfter(endTime)) {
            return false;
        }
        return true;
    }

    /**
     * Evaluates Section 4.1 active occupancy in memory (including CHECKED_IN overstay buffer
     * and PENDING_PAYMENT expiry).
     */
    public boolean isTableBusy(
            List<ReservationTable> tableAllocations,
            Instant reqStart,
            Instant reqEnd,
            Instant now,
            Instant nowPlus15
    ) {
        if (tableAllocations == null || tableAllocations.isEmpty()) {
            return false;
        }
        for (ReservationTable allocation : tableAllocations) {
            Reservation existing = allocation.getReservation();
            if (existing == null || !isOccupyingStatus(existing, now)) {
                continue;
            }
            Instant existingStart = existing.getStartsAt().toInstant();
            Instant existingEnd = existing.getEndsAt().toInstant();
            Instant effectiveEnd = "CHECKED_IN".equalsIgnoreCase(existing.getStatus())
                    && nowPlus15.isAfter(existingEnd)
                    ? nowPlus15
                    : existingEnd;

            if (existingStart.isBefore(reqEnd) && effectiveEnd.isAfter(reqStart)) {
                return true;
            }
        }
        return false;
    }

    public boolean isOccupyingStatus(Reservation reservation, Instant now) {
        String status = normalizeUpper(reservation.getStatus());
        if ("CONFIRMED".equals(status) || "CHECKED_IN".equals(status) || "PENDING_APPROVAL".equals(status)) {
            return true;
        }
        return "PENDING_PAYMENT".equals(status)
                && reservation.getPaymentExpiresAt() != null
                && reservation.getPaymentExpiresAt().toInstant().isAfter(now);
    }

    /**
     * Finds the minimal-waste combination of >= 2 combinable tables within the same area
     * that satisfies sum(minPartySize) <= guestCount <= sum(capacity).
     * Returns table IDs strictly sorted ascending (E09).
     */
    public List<DiningTable> findBestCombinableTables(List<DiningTable> freeActiveTables, int guestCount) {
        Map<String, List<DiningTable>> combinableByArea = new LinkedHashMap<>();
        for (DiningTable table : freeActiveTables) {
            if (!table.isIsActive() || !table.isIsCombinable()) {
                continue;
            }
            String areaKey = Objects.requireNonNullElse(table.getAreaName(), "").trim().toLowerCase();
            combinableByArea.computeIfAbsent(areaKey, k -> new ArrayList<>()).add(table);
        }

        List<DiningTable> bestGroup = null;
        int bestTotalCapacity = Integer.MAX_VALUE;

        for (List<DiningTable> areaTables : combinableByArea.values()) {
            if (areaTables.size() < 2) {
                continue;
            }
            areaTables.sort(Comparator.comparingInt(DiningTable::getCapacity).thenComparingLong(DiningTable::getId));

            int maxPossibleCapacity = areaTables.stream().mapToInt(DiningTable::getCapacity).sum();
            if (maxPossibleCapacity < guestCount) {
                continue;
            }

            List<DiningTable> candidate = searchMinimalCombination(areaTables, guestCount);
            if (candidate == null) {
                continue;
            }
            int candidateCap = candidate.stream().mapToInt(DiningTable::getCapacity).sum();
            if (bestGroup == null
                    || candidateCap < bestTotalCapacity
                    || (candidateCap == bestTotalCapacity && candidate.size() < bestGroup.size())) {
                bestGroup = candidate;
                bestTotalCapacity = candidateCap;
            }
        }

        if (bestGroup == null) {
            return List.of();
        }
        return bestGroup.stream()
                .sorted(Comparator.comparingLong(DiningTable::getId))
                .toList();
    }

    private List<DiningTable> searchMinimalCombination(List<DiningTable> areaTables, int guestCount) {
        // Limit search depth to practical restaurant combinations (up to 6 tables).
        int maxTablesToCombine = Math.min(areaTables.size(), 6);
        BestHolder holder = new BestHolder();
        backtrackCombination(
                areaTables,
                0,
                guestCount,
                maxTablesToCombine,
                0,
                0,
                new ArrayList<>(),
                holder
        );
        return holder.best;
    }

    private void backtrackCombination(
            List<DiningTable> tables,
            int index,
            int guestCount,
            int maxTables,
            int currentCapacity,
            int currentMinParty,
            List<DiningTable> current,
            BestHolder holder
    ) {
        if (current.size() >= 2 && currentCapacity >= guestCount && currentMinParty <= guestCount) {
            if (holder.best == null
                    || currentCapacity < holder.bestCapacity
                    || (currentCapacity == holder.bestCapacity && current.size() < holder.best.size())) {
                holder.best = new ArrayList<>(current);
                holder.bestCapacity = currentCapacity;
            }
            return;
        }
        if (index >= tables.size() || current.size() >= maxTables) {
            return;
        }
        if (holder.best != null && currentCapacity >= holder.bestCapacity) {
            return;
        }

        for (int i = index; i < tables.size(); i++) {
            DiningTable t = tables.get(i);
            int nextMin = currentMinParty + t.getMinPartySize();
            if (nextMin > guestCount) {
                continue;
            }
            current.add(t);
            backtrackCombination(
                    tables,
                    i + 1,
                    guestCount,
                    maxTables,
                    currentCapacity + t.getCapacity(),
                    nextMin,
                    current,
                    holder
            );
            current.remove(current.size() - 1);
        }
    }

    private static final class BestHolder {
        List<DiningTable> best;
        int bestCapacity = Integer.MAX_VALUE;
    }

    private static String normalizeUpper(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }
}
