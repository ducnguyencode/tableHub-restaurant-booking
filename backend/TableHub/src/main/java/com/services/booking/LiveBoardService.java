package com.services.booking;

import com.dto.booking.LiveBoardDtos.LiveBoardReservationItem;
import com.dto.booking.LiveBoardDtos.LiveBoardResponse;
import com.dto.booking.LiveBoardDtos.LiveBoardSummary;
import com.dto.booking.LiveBoardDtos.LiveBoardTableItem;
import com.dto.booking.LiveBoardDtos.WaitlistCandidateSummary;
import com.entities.DiningTable;
import com.entities.Reservation;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.RestaurantMember;
import com.entities.WaitlistEntry;
import com.repositories.booking.BookingDiningTableRepository;
import com.repositories.booking.BookingRestaurantRepository;
import com.repositories.booking.ReservationRepository;
import com.repositories.booking.ReservationTableRepository;
import com.repositories.operations.RestaurantMemberRepository;
import com.repositories.operations.WaitlistEntryRepository;
import com.services.booking.port.BookingActorPort;
import com.services.booking.port.BookingException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Aggregates real-time floor-plan status, in-day reservations, overstay conflicts (E16),
 * and active counter waitlist for Web React and Flutter restaurant operations (P2-T4).
 */
@Service
public class LiveBoardService {

    private static final long UPCOMING_SOON_LOOKBACK_MINUTES = 30L;
    private static final long UPCOMING_SOON_LOOKAHEAD_MINUTES = 60L;

    private final BookingRestaurantRepository restaurantRepository;
    private final BookingDiningTableRepository tableRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationTableRepository reservationTableRepository;
    private final RestaurantMemberRepository memberRepository;
    private final WaitlistEntryRepository waitlistRepository;
    private final BookingPolicyHelper policyHelper;
    private final BookingActorPort actorPort;
    private final Clock clock;

    public LiveBoardService(
            BookingRestaurantRepository restaurantRepository,
            BookingDiningTableRepository tableRepository,
            ReservationRepository reservationRepository,
            ReservationTableRepository reservationTableRepository,
            RestaurantMemberRepository memberRepository,
            WaitlistEntryRepository waitlistRepository,
            BookingPolicyHelper policyHelper,
            BookingActorPort actorPort,
            Clock clock
    ) {
        this.restaurantRepository = restaurantRepository;
        this.tableRepository = tableRepository;
        this.reservationRepository = reservationRepository;
        this.reservationTableRepository = reservationTableRepository;
        this.memberRepository = memberRepository;
        this.waitlistRepository = waitlistRepository;
        this.policyHelper = policyHelper;
        this.actorPort = actorPort;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public LiveBoardResponse getLiveBoard(Long restaurantId, LocalDate requestedDate) {
        requireActiveStaffOrOwner(restaurantId);

        Restaurant restaurant = restaurantRepository.findById(restaurantId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", "Restaurant not found"));

        ZonedDateTime nowVn = ZonedDateTime.now(clock).withZoneSameInstant(BookingTime.VN_ZONE);
        Instant nowInstant = nowVn.toInstant();
        Instant nowPlus15 = nowInstant.plusSeconds(BookingPolicyHelper.OVERSTAY_BUFFER_MINUTES * 60L);
        LocalDate todayVn = nowVn.toLocalDate();
        LocalDate targetDate = requestedDate != null ? requestedDate : todayVn;

        Date dayStart = Date.from(targetDate.atStartOfDay(BookingTime.VN_ZONE).toInstant());
        Date dayEnd = Date.from(targetDate.plusDays(1).atStartOfDay(BookingTime.VN_ZONE).toInstant());
        boolean isToday = targetDate.equals(todayVn);

        List<DiningTable> allTables = tableRepository.findByRestaurantIdOrderByAreaNameAscTableCodeAsc(restaurantId);
        List<Reservation> dayReservations = reservationRepository.findLiveBoardReservations(
                restaurantId, dayStart, dayEnd, isToday);

        Map<Long, List<ReservationTable>> allocationsByResId = new HashMap<>();
        Map<Long, List<Reservation>> reservationsByTableId = new HashMap<>();

        if (!dayReservations.isEmpty()) {
            List<Long> resIds = dayReservations.stream().map(Reservation::getId).toList();
            List<ReservationTable> allAllocations = reservationTableRepository.findByReservationIdInWithTable(resIds);
            for (ReservationTable rt : allAllocations) {
                allocationsByResId.computeIfAbsent(rt.getReservation().getId(), k -> new ArrayList<>()).add(rt);
                reservationsByTableId.computeIfAbsent(rt.getDiningTable().getId(), k -> new ArrayList<>())
                        .add(rt.getReservation());
            }
        }

        // Pre-collect active CHECKED_IN reservations and their effective end times (E16).
        List<Reservation> activeCheckedIn = dayReservations.stream()
                .filter(r -> "CHECKED_IN".equalsIgnoreCase(r.getStatus()))
                .toList();

        List<LiveBoardReservationItem> reservationItems = new ArrayList<>(dayReservations.size());
        int pendingApprovalCount = 0;
        int confirmedCount = 0;
        int checkedInCount = 0;
        int completedCount = 0;

        for (Reservation r : dayReservations) {
            List<ReservationTable> allocs = allocationsByResId.getOrDefault(r.getId(), List.of());
            String status = r.getStatus() != null ? r.getStatus().toUpperCase() : "";
            switch (status) {
                case "PENDING_APPROVAL" -> pendingApprovalCount++;
                case "CONFIRMED" -> confirmedCount++;
                case "CHECKED_IN" -> checkedInCount++;
                case "COMPLETED" -> completedCount++;
                default -> { }
            }

            boolean isOverstay = "CHECKED_IN".equals(status)
                    && nowInstant.isAfter(r.getEndsAt().toInstant());

            List<Long> conflictingCheckedInIds = List.of();
            if (!"CHECKED_IN".equals(status) && policyHelper.isOccupyingStatus(r, nowInstant)) {
                conflictingCheckedInIds = findOverstayConflictsForUpcoming(
                        r, allocs, activeCheckedIn, allocationsByResId, nowPlus15);
            }

            reservationItems.add(LiveBoardReservationItem.from(r, allocs, isOverstay, conflictingCheckedInIds));
        }

        // Compute current floor-plan status per table.
        List<LiveBoardTableItem> tableItems = new ArrayList<>(allTables.size());
        int availableTables = 0;
        int occupiedTables = 0;
        int overstayTables = 0;

        Instant soonStart = nowInstant.minusSeconds(UPCOMING_SOON_LOOKBACK_MINUTES * 60L);
        Instant soonEnd = nowInstant.plusSeconds(UPCOMING_SOON_LOOKAHEAD_MINUTES * 60L);

        for (DiningTable table : allTables) {
            if (!table.isIsActive()) {
                tableItems.add(toTableItem(table, "INACTIVE", null));
                continue;
            }

            List<Reservation> tableReservations = reservationsByTableId.getOrDefault(table.getId(), List.of());
            Reservation checkedInOnTable = tableReservations.stream()
                    .filter(r -> "CHECKED_IN".equalsIgnoreCase(r.getStatus()))
                    .findFirst()
                    .orElse(null);

            if (checkedInOnTable != null) {
                boolean overstay = nowInstant.isAfter(checkedInOnTable.getEndsAt().toInstant());
                String tableStatus = overstay ? "OVERSTAY" : "OCCUPIED";
                if (overstay) {
                    overstayTables++;
                } else {
                    occupiedTables++;
                }
                tableItems.add(toTableItem(table, tableStatus, checkedInOnTable));
                continue;
            }

            Reservation upcomingSoon = tableReservations.stream()
                    .filter(r -> policyHelper.isOccupyingStatus(r, nowInstant))
                    .filter(r -> {
                        Instant s = r.getStartsAt().toInstant();
                        return !s.isBefore(soonStart) && !s.isAfter(soonEnd);
                    })
                    .findFirst()
                    .orElse(null);

            if (upcomingSoon != null) {
                tableItems.add(toTableItem(table, "UPCOMING_SOON", upcomingSoon));
            } else {
                availableTables++;
                tableItems.add(toTableItem(table, "AVAILABLE", null));
            }
        }

        List<WaitlistEntry> activeWaitlistEntries = waitlistRepository
                .findByRestaurantIdAndStatusInOrderByCreatedAtAsc(restaurantId, List.of("WAITING", "CALLED"));
        List<WaitlistCandidateSummary> waitlistSummaries = activeWaitlistEntries.stream()
                .map(WaitlistCandidateSummary::from)
                .toList();

        int waitingCount = (int) activeWaitlistEntries.stream()
                .filter(w -> "WAITING".equalsIgnoreCase(w.getStatus()))
                .count();

        LiveBoardSummary summary = new LiveBoardSummary(
                allTables.size(),
                availableTables,
                occupiedTables,
                overstayTables,
                dayReservations.size(),
                pendingApprovalCount,
                confirmedCount,
                checkedInCount,
                completedCount,
                waitingCount
        );

        return new LiveBoardResponse(
                restaurant.getId(),
                restaurant.getName(),
                targetDate,
                nowVn.toOffsetDateTime(),
                summary,
                tableItems,
                reservationItems,
                waitlistSummaries
        );
    }

    private List<Long> findOverstayConflictsForUpcoming(
            Reservation upcoming,
            List<ReservationTable> upcomingAllocs,
            List<Reservation> activeCheckedIn,
            Map<Long, List<ReservationTable>> allocationsByResId,
            Instant nowPlus15
    ) {
        if (upcomingAllocs.isEmpty() || activeCheckedIn.isEmpty()) {
            return List.of();
        }
        Set<Long> upcomingTableIds = new HashSet<>();
        for (ReservationTable rt : upcomingAllocs) {
            upcomingTableIds.add(rt.getDiningTable().getId());
        }

        Instant upcomingStart = upcoming.getStartsAt().toInstant();
        Instant upcomingEnd = upcoming.getEndsAt().toInstant();
        List<Long> conflictingIds = new ArrayList<>();

        for (Reservation checkedIn : activeCheckedIn) {
            if (checkedIn.getId().equals(upcoming.getId())) {
                continue;
            }
            List<ReservationTable> checkedInAllocs =
                    allocationsByResId.getOrDefault(checkedIn.getId(), List.of());
            boolean sharesTable = checkedInAllocs.stream()
                    .anyMatch(rt -> upcomingTableIds.contains(rt.getDiningTable().getId()));
            if (!sharesTable) {
                continue;
            }
            Instant checkedInEnd = checkedIn.getEndsAt().toInstant();
            Instant effectiveEnd = nowPlus15.isAfter(checkedInEnd) ? nowPlus15 : checkedInEnd;
            if (checkedIn.getStartsAt().toInstant().isBefore(upcomingEnd) && effectiveEnd.isAfter(upcomingStart)) {
                conflictingIds.add(checkedIn.getId());
            }
        }
        return conflictingIds;
    }

    private LiveBoardTableItem toTableItem(DiningTable table, String status, Reservation activeReservation) {
        return new LiveBoardTableItem(
                table.getId(),
                table.getTableCode(),
                table.getAreaName(),
                table.getMinPartySize(),
                table.getCapacity(),
                table.isIsCombinable(),
                table.getPosX(),
                table.getPosY(),
                table.isIsActive(),
                status,
                activeReservation != null ? activeReservation.getId() : null,
                activeReservation != null ? activeReservation.getBookingCode() : null,
                activeReservation != null ? activeReservation.getGuestCount() : null,
                activeReservation != null ? BookingTime.toVnOffsetDateTime(activeReservation.getEndsAt()) : null
        );
    }

    private RestaurantMember requireActiveStaffOrOwner(Long restaurantId) {
        Long userId = actorPort.getCurrentUserId();
        RestaurantMember member = memberRepository.findByRestaurantIdAndUserId(restaurantId, userId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.FORBIDDEN,
                        "FORBIDDEN_RESTAURANT_ACCESS",
                        "User is not an active member of this restaurant"
                ));
        if (!"ACTIVE".equalsIgnoreCase(member.getStatus())
                || (!"OWNER".equalsIgnoreCase(member.getMemberRole())
                && !"STAFF".equalsIgnoreCase(member.getMemberRole()))) {
            throw new BookingException(
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN_RESTAURANT_ACCESS",
                    "User does not have active OWNER or STAFF permission for this restaurant"
            );
        }
        return member;
    }
}
