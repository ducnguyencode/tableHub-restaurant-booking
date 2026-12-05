package com.services.booking;

import com.dto.booking.BookingDtos.ReservationResponse;
import com.dto.booking.LiveBoardDtos.CompleteReservationResponse;
import com.dto.booking.LiveBoardDtos.ConflictingReservationSummary;
import com.dto.booking.LiveBoardDtos.CreateWalkInRequest;
import com.dto.booking.LiveBoardDtos.ExtendReservationRequest;
import com.dto.booking.LiveBoardDtos.ExtendReservationResponse;
import com.dto.booking.LiveBoardDtos.QrCheckInRequest;
import com.dto.booking.LiveBoardDtos.ReasonRequest;
import com.dto.booking.LiveBoardDtos.ReassignTablesRequest;
import com.dto.booking.LiveBoardDtos.WaitlistCandidateSummary;
import com.entities.DiningTable;
import com.entities.Reservation;
import com.entities.ReservationStatusHistory;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.RestaurantMember;
import com.entities.User;
import com.entities.WaitlistEntry;
import com.repositories.booking.BookingDiningTableRepository;
import com.repositories.booking.BookingRestaurantRepository;
import com.repositories.booking.BookingUserRepository;
import com.repositories.booking.ReservationRepository;
import com.repositories.booking.ReservationStatusHistoryRepository;
import com.repositories.booking.ReservationTableRepository;
import com.repositories.operations.RestaurantMemberRepository;
import com.repositories.operations.WaitlistEntryRepository;
import com.services.booking.BookingPolicyHelper.DaySchedule;
import com.services.booking.BookingPolicyHelper.TimeWindow;
import com.services.booking.port.BookingActorPort;
import com.services.booking.port.BookingException;
import com.services.booking.port.RealtimeBoardEventPort;
import com.services.booking.port.ReservationFinancePort;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * In-day restaurant reservation operations (P2-T4):
 * Walk-in seating (with optional waitlist conversion), QR & manual check-in,
 * manual approve/reject, table reassignment/combination, overstay extension,
 * early/normal completion, no-show trust tracking, and restaurant-side cancellation.
 *
 * Enforces E06, E09, E10, E12, E16, E17, E19, E20, E22, and E29.
 */
@Service
public class ReservationOperationsService {

    private static final long MIN_WALK_IN_MINUTES_BEFORE_CLOSE = 30L;
    private static final long CHECK_IN_EARLY_WINDOW_MINUTES = 30L;
    private static final String BOOKING_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final DateTimeFormatter CODE_DATE_FMT = DateTimeFormatter.BASIC_ISO_DATE;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final BookingRestaurantRepository restaurantRepository;
    private final BookingDiningTableRepository tableRepository;
    private final BookingUserRepository userRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationTableRepository reservationTableRepository;
    private final ReservationStatusHistoryRepository historyRepository;
    private final RestaurantMemberRepository memberRepository;
    private final WaitlistEntryRepository waitlistRepository;
    private final BookingPolicyHelper policyHelper;
    private final BookingActorPort actorPort;
    private final RealtimeBoardEventPort boardEventPort;
    private final ReservationFinancePort financePort;
    private final EntityManager entityManager;
    private final Clock clock;

    public ReservationOperationsService(
            BookingRestaurantRepository restaurantRepository,
            BookingDiningTableRepository tableRepository,
            BookingUserRepository userRepository,
            ReservationRepository reservationRepository,
            ReservationTableRepository reservationTableRepository,
            ReservationStatusHistoryRepository historyRepository,
            RestaurantMemberRepository memberRepository,
            WaitlistEntryRepository waitlistRepository,
            BookingPolicyHelper policyHelper,
            BookingActorPort actorPort,
            RealtimeBoardEventPort boardEventPort,
            ReservationFinancePort financePort,
            EntityManager entityManager,
            Clock clock
    ) {
        this.restaurantRepository = restaurantRepository;
        this.tableRepository = tableRepository;
        this.userRepository = userRepository;
        this.reservationRepository = reservationRepository;
        this.reservationTableRepository = reservationTableRepository;
        this.historyRepository = historyRepository;
        this.memberRepository = memberRepository;
        this.waitlistRepository = waitlistRepository;
        this.policyHelper = policyHelper;
        this.actorPort = actorPort;
        this.boardEventPort = boardEventPort;
        this.financePort = financePort;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse createWalkIn(Long restaurantId, CreateWalkInRequest req) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);
        Restaurant restaurant = requireActiveRestaurant(restaurantId);

        ZonedDateTime nowVn = ZonedDateTime.now(clock).withZoneSameInstant(BookingTime.VN_ZONE);
        Instant nowInstant = nowVn.toInstant();
        Date nowDate = Date.from(nowInstant);
        Date nowPlus15Date = Date.from(nowInstant.plusSeconds(BookingPolicyHelper.OVERSTAY_BUFFER_MINUTES * 60L));

        // E06: Resolve active shift and auto-shrink ends_at = closes_at if >= 30 minutes remain.
        ZonedDateTime effectiveEndVn = resolveWalkInEndTime(restaurant, nowVn);
        Date endDate = BookingTime.toDate(effectiveEndVn);

        // E09: Sort all requested table IDs ascending before SELECT ... FOR UPDATE.
        List<Long> sortedTableIds = req.tableIds().stream()
                .distinct()
                .sorted(Comparator.naturalOrder())
                .toList();

        List<DiningTable> lockedTables = tableRepository
                .findActiveByRestaurantIdAndIdInForUpdateOrderByIdAsc(restaurantId, sortedTableIds);
        if (lockedTables.size() != sortedTableIds.size()) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "INVALID_TABLE_SELECTION",
                    "One or more selected tables are inactive or do not belong to this restaurant"
            );
        }

        // E10: Staff may override min_party_size, but total table capacity must fit guestCount.
        int totalCapacity = lockedTables.stream().mapToInt(DiningTable::getCapacity).sum();
        if (totalCapacity < req.guestCount()) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "INSUFFICIENT_TABLE_CAPACITY",
                    "Selected table capacity (" + totalCapacity + ") is less than guest count (" + req.guestCount() + ")"
            );
        }

        boolean conflict = reservationRepository.existsActiveConflictForTables(
                restaurantId, sortedTableIds, nowDate, endDate, nowDate, nowPlus15Date);
        if (conflict) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "TABLE_NOT_AVAILABLE",
                    "One or more selected tables are currently occupied or reserved for this time window"
            );
        }

        WaitlistEntry waitlistEntry = null;
        if (req.waitlistEntryId() != null) {
            waitlistEntry = waitlistRepository.findByIdAndRestaurantId(req.waitlistEntryId(), restaurantId)
                    .orElseThrow(() -> new BookingException(
                            HttpStatus.NOT_FOUND, "WAITLIST_NOT_FOUND", "Waitlist entry not found"));
            if (!"WAITING".equalsIgnoreCase(waitlistEntry.getStatus())
                    && !"CALLED".equalsIgnoreCase(waitlistEntry.getStatus())) {
                throw new BookingException(
                        HttpStatus.CONFLICT,
                        "INVALID_WAITLIST_STATUS",
                        "Waitlist entry is no longer active (current status: " + waitlistEntry.getStatus() + ")"
                );
            }
        }

        String resolvedName = firstNonBlank(req.contactName(),
                waitlistEntry != null ? waitlistEntry.getContactName() : null);
        String resolvedPhone = firstNonBlank(req.contactPhone(),
                waitlistEntry != null ? waitlistEntry.getContactPhone() : null);

        Reservation reservation = new Reservation();
        reservation.setBookingCode(generateWalkInCode(nowVn.toLocalDate()));
        reservation.setQrToken(generateQrToken());
        reservation.setUser(null);
        reservation.setRestaurant(restaurant);
        reservation.setPromotion(null);
        reservation.setSource("WALK_IN");
        reservation.setContactName(resolvedName);
        reservation.setContactPhone(resolvedPhone);
        reservation.setGuestCount(req.guestCount());
        reservation.setStartsAt(nowDate);
        reservation.setEndsAt(endDate);
        reservation.setStatus("CHECKED_IN");
        reservation.setDepositRequiredAmount(0L);
        reservation.setPreorderTotalEstimate(0L);
        reservation.setNote(trimToNull(req.note()));
        reservation.setInternalStaffNote(trimToNull(req.internalStaffNote()));
        reservation.setCheckedInAt(nowDate);
        reservation.setCreatedAt(nowDate);
        reservation.setUpdatedAt(nowDate);

        Reservation saved = reservationRepository.save(reservation);
        User staffRef = entityManager.getReference(User.class, member.getUser().getId());

        List<ReservationTable> savedTables = new ArrayList<>(lockedTables.size());
        for (DiningTable table : lockedTables) {
            ReservationTable rt = new ReservationTable();
            rt.setRestaurantId(restaurantId);
            rt.setReservation(saved);
            rt.setDiningTable(table);
            rt.setAssignedBy(staffRef);
            savedTables.add(reservationTableRepository.save(rt));
        }

        String historyReason = waitlistEntry != null
                ? "Walk-in seated from waitlist " + waitlistEntry.getQueueNumber()
                : "Walk-in seated at counter";
        recordStatusHistory(saved, staffRef, member.getMemberRole(), null, "CHECKED_IN", historyReason, nowDate);

        if (waitlistEntry != null) {
            waitlistEntry.setStatus("SEATED");
            waitlistEntry.setReservation(saved);
            waitlistEntry.setSeatedAt(nowDate);
            waitlistRepository.save(waitlistEntry);
        }

        boardEventPort.publishBoardUpdated(restaurantId, "WALK_IN_CREATED", saved.getId());
        return ReservationResponse.from(saved, savedTables, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse checkInByQr(Long restaurantId, QrCheckInRequest req) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);

        // E19 & E22: Lock reservation by exact (qr_token, restaurant_id).
        Reservation reservation = reservationRepository
                .findByQrTokenAndRestaurantIdForUpdate(req.qrToken().trim(), restaurantId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND,
                        "INVALID_QR_TOKEN",
                        "QR token is invalid or does not belong to this restaurant"
                ));

        return executeCheckIn(restaurantId, reservation, member, "Checked in via QR scan");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse checkIn(Long restaurantId, Long reservationId, String note) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);
        Reservation reservation = lockReservationOrThrow(restaurantId, reservationId);
        String reason = firstNonBlank(note, "Checked in manually by staff");
        return executeCheckIn(restaurantId, reservation, member, reason);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse approve(Long restaurantId, Long reservationId, String note) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);
        Reservation reservation = lockReservationOrThrow(restaurantId, reservationId);

        if (!"PENDING_APPROVAL".equalsIgnoreCase(reservation.getStatus())) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Only PENDING_APPROVAL reservations can be approved (current status: " + reservation.getStatus() + ")"
            );
        }

        Instant nowInstant = clock.instant();
        if (reservation.getApprovalExpiresAt() != null
                && nowInstant.isAfter(reservation.getApprovalExpiresAt().toInstant())) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "APPROVAL_EXPIRED",
                    "Manual approval window has already expired"
            );
        }
        if (!nowInstant.isBefore(reservation.getEndsAt().toInstant())) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "RESERVATION_WINDOW_ENDED",
                    "Cannot approve a reservation whose dining window has already ended"
            );
        }

        Date nowDate = Date.from(nowInstant);
        String previousStatus = reservation.getStatus();
        reservation.setStatus("CONFIRMED");
        reservation.setUpdatedAt(nowDate);
        Reservation saved = reservationRepository.save(reservation);

        User staffRef = entityManager.getReference(User.class, member.getUser().getId());
        recordStatusHistory(saved, staffRef, member.getMemberRole(), previousStatus, "CONFIRMED",
                firstNonBlank(note, "Approved by restaurant staff"), nowDate);

        boardEventPort.publishBoardUpdated(restaurantId, "RESERVATION_APPROVED", saved.getId());
        List<ReservationTable> tables = reservationTableRepository.findByReservationIdWithTable(saved.getId());
        return ReservationResponse.from(saved, tables, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse reject(Long restaurantId, Long reservationId, ReasonRequest req) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);
        Reservation reservation = lockReservationOrThrow(restaurantId, reservationId);

        if (!"PENDING_APPROVAL".equalsIgnoreCase(reservation.getStatus())) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Only PENDING_APPROVAL reservations can be rejected (current status: " + reservation.getStatus() + ")"
            );
        }

        Date nowDate = Date.from(clock.instant());
        String previousStatus = reservation.getStatus();
        String reason = req.reason().trim();
        reservation.setStatus("REJECTED");
        reservation.setCancelledAt(nowDate);
        reservation.setCancelReason(reason);
        reservation.setUpdatedAt(nowDate);
        Reservation saved = reservationRepository.save(reservation);

        User staffRef = entityManager.getReference(User.class, member.getUser().getId());
        recordStatusHistory(saved, staffRef, member.getMemberRole(), previousStatus, "REJECTED", reason, nowDate);

        financePort.onReservationRejected(restaurantId, saved.getId(), reason);
        boardEventPort.publishBoardUpdated(restaurantId, "RESERVATION_REJECTED", saved.getId());
        List<ReservationTable> tables = reservationTableRepository.findByReservationIdWithTable(saved.getId());
        return ReservationResponse.from(saved, tables, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse reassignTables(Long restaurantId, Long reservationId, ReassignTablesRequest req) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);
        Reservation reservation = lockReservationOrThrow(restaurantId, reservationId);

        String status = reservation.getStatus() != null ? reservation.getStatus().toUpperCase() : "";
        if (!Set.of("CONFIRMED", "CHECKED_IN", "PENDING_APPROVAL", "PENDING_PAYMENT").contains(status)) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Cannot reassign tables for reservation in status " + reservation.getStatus()
            );
        }

        List<Long> sortedNewTableIds = req.tableIds().stream()
                .distinct()
                .sorted(Comparator.naturalOrder())
                .toList();

        List<ReservationTable> existingAllocations =
                reservationTableRepository.findByReservationIdWithTable(reservation.getId());
        Set<Long> involvedIds = new HashSet<>(sortedNewTableIds);
        for (ReservationTable rt : existingAllocations) {
            involvedIds.add(rt.getDiningTable().getId());
        }

        // E09: Always lock ALL involved tables (old + new) in strictly ascending ID order to eliminate deadlocks.
        List<Long> allSortedInvolvedIds = involvedIds.stream()
                .sorted(Comparator.naturalOrder())
                .toList();
        List<DiningTable> lockedInvolved = tableRepository
                .findByRestaurantIdAndIdInForUpdateOrderByIdAsc(restaurantId, allSortedInvolvedIds);

        Map<Long, DiningTable> lockedById = new HashMap<>();
        for (DiningTable t : lockedInvolved) {
            lockedById.put(t.getId(), t);
        }

        List<DiningTable> targetTables = new ArrayList<>(sortedNewTableIds.size());
        for (Long targetId : sortedNewTableIds) {
            DiningTable target = lockedById.get(targetId);
            if (target == null || !target.isIsActive()) {
                throw new BookingException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "INVALID_TABLE_SELECTION",
                        "Target table " + targetId + " is inactive or does not belong to this restaurant"
                );
            }
            targetTables.add(target);
        }

        int totalCapacity = targetTables.stream().mapToInt(DiningTable::getCapacity).sum();
        if (totalCapacity < reservation.getGuestCount()) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "INSUFFICIENT_TABLE_CAPACITY",
                    "Target table capacity (" + totalCapacity + ") is less than guest count ("
                            + reservation.getGuestCount() + ")"
            );
        }

        Instant nowInstant = clock.instant();
        Date nowDate = Date.from(nowInstant);
        Date nowPlus15Date = Date.from(nowInstant.plusSeconds(BookingPolicyHelper.OVERSTAY_BUFFER_MINUTES * 60L));

        boolean conflict = reservationRepository.existsActiveConflictForTablesExcludingReservation(
                restaurantId,
                sortedNewTableIds,
                reservation.getId(),
                reservation.getStartsAt(),
                reservation.getEndsAt(),
                nowDate,
                nowPlus15Date
        );
        if (conflict) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "TABLE_NOT_AVAILABLE",
                    "One or more target tables have a conflicting active reservation"
            );
        }

        // Replace allocations cleanly while preserving booking_code and qr_token.
        reservationTableRepository.deleteAllByReservationId(reservation.getId());
        reservationTableRepository.flush();

        User staffRef = entityManager.getReference(User.class, member.getUser().getId());
        List<ReservationTable> newAllocations = new ArrayList<>(targetTables.size());
        for (DiningTable table : targetTables) {
            ReservationTable rt = new ReservationTable();
            rt.setRestaurantId(restaurantId);
            rt.setReservation(reservation);
            rt.setDiningTable(table);
            rt.setAssignedBy(staffRef);
            newAllocations.add(reservationTableRepository.save(rt));
        }

        reservation.setUpdatedAt(nowDate);
        Reservation saved = reservationRepository.save(reservation);

        String tableCodes = targetTables.stream().map(DiningTable::getTableCode).collect(Collectors.joining(", "));
        String reason = "Tables reassigned to [" + tableCodes + "]"
                + (req.reason() != null && !req.reason().isBlank() ? " - " + req.reason().trim() : "");
        recordStatusHistory(saved, staffRef, member.getMemberRole(), status, status, reason, nowDate);

        boardEventPort.publishBoardUpdated(restaurantId, "TABLES_REASSIGNED", saved.getId());
        return ReservationResponse.from(saved, newAllocations, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ExtendReservationResponse extendReservation(
            Long restaurantId,
            Long reservationId,
            ExtendReservationRequest req
    ) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);
        Reservation reservation = lockReservationOrThrow(restaurantId, reservationId);

        String status = reservation.getStatus() != null ? reservation.getStatus().toUpperCase() : "";
        if (!"CHECKED_IN".equals(status) && !"CONFIRMED".equals(status)) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Only CHECKED_IN or CONFIRMED reservations can be extended (current status: "
                            + reservation.getStatus() + ")"
            );
        }

        ZonedDateTime currentEndVn = BookingTime.toVnZonedDateTime(reservation.getEndsAt());
        ZonedDateTime newEndVn;
        if (req.newEndsAt() != null) {
            newEndVn = BookingTime.toVnZonedDateTime(req.newEndsAt());
        } else if (req.extraMinutes() != null) {
            newEndVn = currentEndVn.plusMinutes(req.extraMinutes());
        } else {
            throw new BookingException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_EXTENSION_REQUEST",
                    "Either extraMinutes or newEndsAt must be provided"
            );
        }

        if (!newEndVn.isAfter(currentEndVn)) {
            throw new BookingException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_EXTENSION_TIME",
                    "New end time must be strictly after the current end time"
            );
        }

        Instant nowInstant = clock.instant();
        Date nowDate = Date.from(nowInstant);
        Date newEndDate = BookingTime.toDate(newEndVn);

        reservation.setEndsAt(newEndDate);
        reservation.setUpdatedAt(nowDate);
        Reservation saved = reservationRepository.save(reservation);

        List<ReservationTable> assignedTables =
                reservationTableRepository.findByReservationIdWithTable(saved.getId());
        List<Long> assignedTableIds = assignedTables.stream()
                .map(rt -> rt.getDiningTable().getId())
                .toList();

        List<ConflictingReservationSummary> conflicts = List.of();
        if (!assignedTableIds.isEmpty()) {
            conflicts = reservationRepository.findConflictingReservationsForExtension(
                            restaurantId,
                            assignedTableIds,
                            saved.getId(),
                            saved.getStartsAt(),
                            newEndDate,
                            nowDate
                    )
                    .stream()
                    .map(ConflictingReservationSummary::from)
                    .toList();
        }

        User staffRef = entityManager.getReference(User.class, member.getUser().getId());
        String reason = "Extended endsAt to " + newEndVn.toOffsetDateTime()
                + (req.reason() != null && !req.reason().isBlank() ? " - " + req.reason().trim() : "");
        recordStatusHistory(saved, staffRef, member.getMemberRole(), status, status, reason, nowDate);

        boardEventPort.publishBoardUpdated(restaurantId, "RESERVATION_EXTENDED", saved.getId());
        return new ExtendReservationResponse(
                ReservationResponse.from(saved, assignedTables, false),
                !conflicts.isEmpty(),
                conflicts
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CompleteReservationResponse completeReservation(Long restaurantId, Long reservationId, String note) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);
        Reservation reservation = lockReservationOrThrow(restaurantId, reservationId);

        if (!"CHECKED_IN".equalsIgnoreCase(reservation.getStatus())) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Only CHECKED_IN reservations can be completed (current status: " + reservation.getStatus() + ")"
            );
        }

        Date nowDate = Date.from(clock.instant());
        String previousStatus = reservation.getStatus();
        reservation.setStatus("COMPLETED");
        reservation.setCompletedAt(nowDate);
        reservation.setUpdatedAt(nowDate);
        Reservation saved = reservationRepository.save(reservation);

        User staffRef = entityManager.getReference(User.class, member.getUser().getId());
        recordStatusHistory(saved, staffRef, member.getMemberRole(), previousStatus, "COMPLETED",
                firstNonBlank(note, "Dining completed and table released"), nowDate);

        financePort.onReservationCompleted(restaurantId, saved.getId());
        boardEventPort.publishBoardUpdated(restaurantId, "RESERVATION_COMPLETED", saved.getId());

        List<ReservationTable> assignedTables =
                reservationTableRepository.findByReservationIdWithTable(saved.getId());
        int freedCapacity = assignedTables.stream()
                .mapToInt(rt -> rt.getDiningTable().getCapacity())
                .sum();

        List<WaitlistCandidateSummary> suggestions = freedCapacity > 0
                ? waitlistRepository
                .findByRestaurantIdAndStatusAndGuestCountLessThanEqualOrderByCreatedAtAsc(
                        restaurantId, "WAITING", freedCapacity)
                .stream()
                .map(WaitlistCandidateSummary::from)
                .toList()
                : List.of();

        return new CompleteReservationResponse(
                ReservationResponse.from(saved, assignedTables, false),
                freedCapacity,
                suggestions
        );
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse markNoShow(Long restaurantId, Long reservationId, String note) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);
        Restaurant restaurant = restaurantRepository.findById(restaurantId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", "Restaurant not found"));

        Reservation reservation = lockReservationOrThrow(restaurantId, reservationId);
        if (!"CONFIRMED".equalsIgnoreCase(reservation.getStatus())) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Only CONFIRMED reservations can be marked NO_SHOW (current status: "
                            + reservation.getStatus() + ")"
            );
        }

        // E20: NO_SHOW is only allowed when NOW() >= starts_at + grace_period_minutes.
        Instant nowInstant = clock.instant();
        int graceMinutes = restaurant.getGracePeriodMinutes();
        Instant earliestNoShow = reservation.getStartsAt().toInstant().plusSeconds(graceMinutes * 60L);
        if (nowInstant.isBefore(earliestNoShow)) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "NO_SHOW_TOO_EARLY",
                    "Cannot mark NO_SHOW before scheduled start time plus " + graceMinutes + "-minute grace period"
            );
        }

        Date nowDate = Date.from(nowInstant);
        String previousStatus = reservation.getStatus();
        reservation.setStatus("NO_SHOW");
        reservation.setUpdatedAt(nowDate);
        Reservation saved = reservationRepository.save(reservation);

        // E12: Increment customer's no_show_count_30d and enable force_deposit_flag when >= 3.
        if (saved.getUser() != null) {
            User customer = userRepository.findByIdForUpdate(saved.getUser().getId()).orElse(null);
            if (customer != null) {
                int updatedNoShowCount = customer.getNoShowCount30d() + 1;
                customer.setNoShowCount30d(updatedNoShowCount);
                if (updatedNoShowCount >= BookingPolicyHelper.NO_SHOW_FORCE_DEPOSIT_THRESHOLD) {
                    customer.setForceDepositFlag(true);
                }
                customer.setUpdatedAt(nowDate);
                userRepository.save(customer);
            }
        }

        User staffRef = entityManager.getReference(User.class, member.getUser().getId());
        recordStatusHistory(saved, staffRef, member.getMemberRole(), previousStatus, "NO_SHOW",
                firstNonBlank(note, "Customer did not arrive within grace period"), nowDate);

        financePort.onReservationNoShow(restaurantId, saved.getId());
        boardEventPort.publishBoardUpdated(restaurantId, "RESERVATION_NO_SHOW", saved.getId());

        List<ReservationTable> tables = reservationTableRepository.findByReservationIdWithTable(saved.getId());
        return ReservationResponse.from(saved, tables, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse cancelByRestaurant(Long restaurantId, Long reservationId, ReasonRequest req) {
        RestaurantMember member = requireActiveStaffOrOwner(restaurantId);
        Reservation reservation = lockReservationOrThrow(restaurantId, reservationId);

        String status = reservation.getStatus() != null ? reservation.getStatus().toUpperCase() : "";
        if (!Set.of("CONFIRMED", "PENDING_APPROVAL", "PENDING_PAYMENT").contains(status)) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Cannot cancel reservation in current status " + reservation.getStatus()
            );
        }

        Date nowDate = Date.from(clock.instant());
        String reason = req.reason().trim();
        reservation.setStatus("CANCELLED");
        reservation.setCancelledAt(nowDate);
        reservation.setCancelReason(reason);
        reservation.setUpdatedAt(nowDate);
        Reservation saved = reservationRepository.save(reservation);

        User staffRef = entityManager.getReference(User.class, member.getUser().getId());
        recordStatusHistory(saved, staffRef, member.getMemberRole(), status, "CANCELLED", reason, nowDate);

        financePort.onReservationCancelledByRestaurant(restaurantId, saved.getId(), reason);
        boardEventPort.publishBoardUpdated(restaurantId, "RESERVATION_CANCELLED", saved.getId());

        List<ReservationTable> tables = reservationTableRepository.findByReservationIdWithTable(saved.getId());
        return ReservationResponse.from(saved, tables, false);
    }

    private ReservationResponse executeCheckIn(
            Long restaurantId,
            Reservation reservation,
            RestaurantMember member,
            String reason
    ) {
        if (!"CONFIRMED".equalsIgnoreCase(reservation.getStatus())) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Only CONFIRMED reservations can be checked in (current status: " + reservation.getStatus() + ")"
            );
        }

        // E20: CHECKED_IN is strictly allowed within [starts_at - 30 minutes, ends_at).
        Instant nowInstant = clock.instant();
        Instant earliestAllowed = reservation.getStartsAt().toInstant()
                .minusSeconds(CHECK_IN_EARLY_WINDOW_MINUTES * 60L);
        Instant endsAtInstant = reservation.getEndsAt().toInstant();

        if (nowInstant.isBefore(earliestAllowed)) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "CHECK_IN_TOO_EARLY",
                    "Check-in opens 30 minutes before the scheduled start time"
            );
        }
        if (!nowInstant.isBefore(endsAtInstant)) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "CHECK_IN_WINDOW_EXPIRED",
                    "Reservation dining window has already ended"
            );
        }

        Date nowDate = Date.from(nowInstant);
        String previousStatus = reservation.getStatus();
        reservation.setStatus("CHECKED_IN");
        reservation.setCheckedInAt(nowDate);
        reservation.setUpdatedAt(nowDate);
        Reservation saved = reservationRepository.save(reservation);

        User staffRef = entityManager.getReference(User.class, member.getUser().getId());
        recordStatusHistory(saved, staffRef, member.getMemberRole(), previousStatus, "CHECKED_IN", reason, nowDate);

        boardEventPort.publishBoardUpdated(restaurantId, "RESERVATION_CHECKED_IN", saved.getId());
        List<ReservationTable> tables = reservationTableRepository.findByReservationIdWithTable(saved.getId());
        return ReservationResponse.from(saved, tables, false);
    }

    private ZonedDateTime resolveWalkInEndTime(Restaurant restaurant, ZonedDateTime nowVn) {
        DaySchedule daySchedule = policyHelper.resolveDaySchedule(restaurant.getId(), nowVn.toLocalDate());
        if (daySchedule.closed() || daySchedule.shifts().isEmpty()) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "RESTAURANT_CLOSED_ON_DATE",
                    "Restaurant is closed today"
            );
        }

        LocalTime nowTime = nowVn.toLocalTime();
        TimeWindow activeShift = null;
        for (TimeWindow shift : daySchedule.shifts()) {
            if (!nowTime.isBefore(shift.opensAt()) && nowTime.isBefore(shift.closesAt())) {
                activeShift = shift;
                break;
            }
        }
        if (activeShift == null) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "OUTSIDE_OPENING_SHIFT",
                    "Walk-in seating is only allowed during active operating hours"
            );
        }

        ZonedDateTime shiftCloseVn = ZonedDateTime.of(nowVn.toLocalDate(), activeShift.closesAt(), BookingTime.VN_ZONE);
        long remainingMinutes = Duration.between(nowVn, shiftCloseVn).toMinutes();
        if (remainingMinutes < MIN_WALK_IN_MINUTES_BEFORE_CLOSE) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "TOO_CLOSE_TO_CLOSING",
                    "Less than " + MIN_WALK_IN_MINUTES_BEFORE_CLOSE + " minutes remain before shift closing time"
            );
        }

        ZonedDateTime normalEndVn = nowVn.plusMinutes(restaurant.getEstimatedTurnMinutes());
        // E06: Automatically shrink ends_at to closes_at when >= 30 minutes remain.
        return normalEndVn.isAfter(shiftCloseVn) ? shiftCloseVn : normalEndVn;
    }

    private Restaurant requireActiveRestaurant(Long restaurantId) {
        Restaurant restaurant = restaurantRepository.findById(restaurantId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", "Restaurant not found"));
        if (!"ACTIVE".equalsIgnoreCase(restaurant.getStatus())) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "RESTAURANT_NOT_ACTIVE",
                    "Restaurant is not currently active"
            );
        }
        return restaurant;
    }

    private Reservation lockReservationOrThrow(Long restaurantId, Long reservationId) {
        return reservationRepository.findByIdAndRestaurantIdForUpdate(reservationId, restaurantId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND", "Reservation not found in this restaurant"));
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

    private void recordStatusHistory(
            Reservation reservation,
            User actor,
            String memberRole,
            String fromStatus,
            String toStatus,
            String reason,
            Date changedAt
    ) {
        ReservationStatusHistory history = new ReservationStatusHistory();
        history.setReservation(reservation);
        history.setUser(actor);
        history.setActorType("OWNER".equalsIgnoreCase(memberRole) ? "OWNER" : "STAFF");
        history.setFromStatus(fromStatus);
        history.setToStatus(toStatus);
        history.setReason(reason);
        history.setChangedAt(changedAt);
        historyRepository.save(history);
    }

    private String generateWalkInCode(LocalDate date) {
        StringBuilder suffix = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            suffix.append(BOOKING_CODE_ALPHABET.charAt(SECURE_RANDOM.nextInt(BOOKING_CODE_ALPHABET.length())));
        }
        return "WI-" + date.format(CODE_DATE_FMT) + "-" + suffix;
    }

    private String generateQrToken() {
        byte[] bytes = new byte[24];
        SECURE_RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(String primary, String fallback) {
        String p = trimToNull(primary);
        return p != null ? p : trimToNull(fallback);
    }
}
