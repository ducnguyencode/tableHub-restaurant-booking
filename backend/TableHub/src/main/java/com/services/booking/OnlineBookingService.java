package com.services.booking;

import com.dto.booking.BookingDtos.CancelReservationRequest;
import com.dto.booking.BookingDtos.CancelReservationResponse;
import com.dto.booking.BookingDtos.CreateReservationRequest;
import com.dto.booking.BookingDtos.PreorderItemRequest;
import com.dto.booking.BookingDtos.ReservationResponse;
import com.dto.booking.BookingDtos.ReservationSummaryResponse;
import com.dto.booking.BookingDtos.UpdateReservationRequest;
import com.entities.DiningTable;
import com.entities.MenuItem;
import com.entities.Promotion;
import com.entities.Reservation;
import com.entities.ReservationItem;
import com.entities.ReservationStatusHistory;
import com.entities.ReservationTable;
import com.entities.Restaurant;
import com.entities.User;
import com.repositories.booking.BookingDiningTableRepository;
import com.repositories.booking.BookingMenuItemRepository;
import com.repositories.booking.BookingPromotionRepository;
import com.repositories.booking.BookingRestaurantRepository;
import com.repositories.booking.BookingUserRepository;
import com.repositories.booking.ReservationItemRepository;
import com.repositories.booking.ReservationRepository;
import com.repositories.booking.ReservationStatusHistoryRepository;
import com.repositories.booking.ReservationTableRepository;
import com.services.booking.BookingPolicyHelper.DaySchedule;
import com.services.booking.BookingPolicyHelper.DepositEvaluation;
import com.services.booking.port.BookingActorPort;
import com.services.booking.port.BookingException;
import com.services.booking.port.RealtimeBoardEventPort;
import com.services.booking.port.ReservationFinancePort;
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
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Core Online Booking Engine (P2-T3 & P3-T2):
 * handles online booking with pre-order price snapshots (E25), customer self-modification
 * before cutoff, customer cancellation with free/forfeit deposit policy (E18, E19),
 * and READ_COMMITTED pessimistic write locking (E01-E05, E07-E12, E16, E22).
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
    private final BookingMenuItemRepository menuItemRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationTableRepository reservationTableRepository;
    private final ReservationItemRepository reservationItemRepository;
    private final ReservationStatusHistoryRepository historyRepository;
    private final BookingPolicyHelper policyHelper;
    private final AvailabilityService availabilityService;
    private final BookingActorPort actorPort;
    private final RealtimeBoardEventPort boardEventPort;
    private final ReservationFinancePort financePort;
    private final Clock clock;

    public OnlineBookingService(
            BookingRestaurantRepository restaurantRepository,
            BookingUserRepository userRepository,
            BookingDiningTableRepository tableRepository,
            BookingPromotionRepository promotionRepository,
            BookingMenuItemRepository menuItemRepository,
            ReservationRepository reservationRepository,
            ReservationTableRepository reservationTableRepository,
            ReservationItemRepository reservationItemRepository,
            ReservationStatusHistoryRepository historyRepository,
            BookingPolicyHelper policyHelper,
            AvailabilityService availabilityService,
            BookingActorPort actorPort,
            RealtimeBoardEventPort boardEventPort,
            ReservationFinancePort financePort,
            Clock clock
    ) {
        this.restaurantRepository = restaurantRepository;
        this.userRepository = userRepository;
        this.tableRepository = tableRepository;
        this.promotionRepository = promotionRepository;
        this.menuItemRepository = menuItemRepository;
        this.reservationRepository = reservationRepository;
        this.reservationTableRepository = reservationTableRepository;
        this.reservationItemRepository = reservationItemRepository;
        this.historyRepository = historyRepository;
        this.policyHelper = policyHelper;
        this.availabilityService = availabilityService;
        this.actorPort = actorPort;
        this.boardEventPort = boardEventPort;
        this.financePort = financePort;
        this.clock = clock;
    }

    private record PreparedPreorderItem(MenuItem menuItem, int quantity, String itemNote) {
        long lineTotal() {
            return menuItem.getPrice() * quantity;
        }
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
        if (!"USER".equals(customer.getPlatformRole())) {
            throw new BookingException(
                    HttpStatus.FORBIDDEN, "CUSTOMER_REQUIRED", "Use a customer account to book a table.");
        }

        enforceCustomerAntiSpam(customer.getId(), reqStartDate, reqEndDate, nowDate);

        // 5. Validate optional promotion & pre-order menu items (E25).
        Promotion promotion = validateOptionalPromotion(
                req.promotionId(), restaurant.getId(), startVn, req.guestCount());
        List<PreparedPreorderItem> preparedPreorderItems =
                validateAndPreparePreorderItems(restaurant.getId(), req.preorderItems());
        long preorderTotalEstimate = preparedPreorderItems.stream()
                .mapToLong(PreparedPreorderItem::lineTotal)
                .sum();

        // 6. Allocate table(s) using PESSIMISTIC_WRITE locks in READ_COMMITTED (E08, E09, E10).
        List<DiningTable> allocatedTables = allocateTablesWithPessimisticLock(
                restaurant, req.guestCount(), startVn, reqStartDate, reqEndDate, nowDate, nowPlus15Date, null);

        // 7. Apply no-show trust policy (E12) & deposit / confirmation rules.
        if (customer.getNoShowCount30d() >= BookingPolicyHelper.NO_SHOW_FORCE_DEPOSIT_THRESHOLD
                && !customer.isForceDepositFlag()) {
            customer.setForceDepositFlag(true);
            userRepository.save(customer);
        }

        DepositEvaluation depositEval = policyHelper.evaluateDeposit(
                restaurant,
                daySchedule.specialSchedule(),
                customer,
                req.guestCount(),
                preorderTotalEstimate,
                !preparedPreorderItems.isEmpty()
        );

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

        // 8. Persist reservation, table allocations, pre-order snapshots, and audit history atomically.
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
        reservation.setPreorderTotalEstimate(preorderTotalEstimate);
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
            rt.setAssignedBy(null);
            savedAllocations.add(reservationTableRepository.save(rt));
        }

        // E25: Snapshot item name and unit price at booking time so later menu price updates never alter past orders.
        List<ReservationItem> savedPreorderItems = new ArrayList<>(preparedPreorderItems.size());
        for (PreparedPreorderItem prepared : preparedPreorderItems) {
            ReservationItem item = new ReservationItem();
            item.setReservation(savedReservation);
            item.setMenuItem(prepared.menuItem());
            item.setItemNameSnapshot(prepared.menuItem().getName());
            item.setUnitPriceSnapshot(prepared.menuItem().getPrice());
            item.setQuantity(prepared.quantity());
            item.setItemNote(prepared.itemNote());
            savedPreorderItems.add(reservationItemRepository.save(item));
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

        boardEventPort.publishBoardUpdated(restaurant.getId(), "ONLINE_RESERVATION_CREATED", savedReservation.getId());
        return ReservationResponse.from(savedReservation, savedAllocations, savedPreorderItems, true);
    }

    /**
     * Allows a customer to modify arrival time, guest count, promotion, or contact info
     * prior to the restaurant's free_cancel_cutoff_minutes deadline (Rule 2.3).
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse updateMyReservation(Long reservationId, UpdateReservationRequest req) {
        Long customerId = actorPort.getCurrentUserId();
        ZonedDateTime nowVn = ZonedDateTime.now(clock).withZoneSameInstant(BookingTime.VN_ZONE);
        Instant nowInstant = nowVn.toInstant();
        Instant nowPlus15 = nowInstant.plusSeconds(BookingPolicyHelper.OVERSTAY_BUFFER_MINUTES * 60L);
        Date nowDate = Date.from(nowInstant);
        Date nowPlus15Date = Date.from(nowPlus15);

        Reservation reservation = reservationRepository.findByIdAndCustomerIdForUpdate(reservationId, customerId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND", "Reservation not found"));

        String status = reservation.getStatus() != null ? reservation.getStatus().toUpperCase() : "";
        boolean modifiablePendingPayment = "PENDING_PAYMENT".equals(status)
                && reservation.getPaymentExpiresAt() != null
                && reservation.getPaymentExpiresAt().toInstant().isAfter(nowInstant);
        if (!"CONFIRMED".equals(status) && !"PENDING_APPROVAL".equals(status) && !modifiablePendingPayment) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Reservation in status " + reservation.getStatus() + " cannot be modified"
            );
        }

        Restaurant restaurant = restaurantRepository.findById(reservation.getRestaurant().getId())
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", "Restaurant not found"));
        if (!"ACTIVE".equalsIgnoreCase(restaurant.getStatus())) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "RESTAURANT_NOT_ACTIVE",
                    "Restaurant is not currently active"
            );
        }

        // Enforce modification deadline (free_cancel_cutoff_minutes before current starts_at).
        Instant cutoffInstant = reservation.getStartsAt().toInstant()
                .minusSeconds(restaurant.getFreeCancelCutoffMinutes() * 60L);
        if (nowInstant.isAfter(cutoffInstant)) {
            throw new BookingException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "MODIFICATION_CUTOFF_PASSED",
                    "Reservations can only be modified at least " + restaurant.getFreeCancelCutoffMinutes()
                            + " minutes before the scheduled start time"
            );
        }

        ZonedDateTime oldStartVn = BookingTime.toVnZonedDateTime(reservation.getStartsAt());
        ZonedDateTime newStartVn = req.startsAt() != null
                ? BookingTime.toVnZonedDateTime(req.startsAt())
                : oldStartVn;
        int newGuestCount = req.guestCount() != null ? req.guestCount() : reservation.getGuestCount();

        boolean timeOrPartyChanged = !newStartVn.toInstant().equals(oldStartVn.toInstant())
                || newGuestCount != reservation.getGuestCount();

        ZonedDateTime newEndVn = newStartVn.plusMinutes(restaurant.getEstimatedTurnMinutes());
        Date newStartDate = BookingTime.toDate(newStartVn);
        Date newEndDate = BookingTime.toDate(newEndVn);

        if (timeOrPartyChanged) {
            validateSlotAlignment(newStartVn, restaurant.getSlotStepMinutes());
            validateAdvanceWindow(newStartVn, nowVn, restaurant);

            DaySchedule daySchedule = policyHelper.resolveDaySchedule(restaurant.getId(), newStartVn.toLocalDate());
            if (daySchedule.closed()) {
                throw new BookingException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "RESTAURANT_CLOSED_ON_DATE",
                        "Restaurant is closed on " + newStartVn.toLocalDate()
                );
            }
            if (!policyHelper.fitsWithinSingleShift(newStartVn, newEndVn, daySchedule.shifts())) {
                throw new BookingException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "OUTSIDE_OPENING_SHIFT",
                        "Requested time and dining duration (" + restaurant.getEstimatedTurnMinutes()
                                + " minutes) must fit entirely within one operating shift"
                );
            }

            // E11: Ensure modified window does not overlap another active reservation of the same customer.
            if (reservationRepository.existsOverlappingActiveByCustomerIdExcludingReservation(
                    customerId, reservation.getId(), newStartDate, newEndDate, nowDate)) {
                throw new BookingException(
                        HttpStatus.CONFLICT,
                        "OVERLAPPING_CUSTOMER_RESERVATION",
                        "You already have another active reservation overlapping this time window"
                );
            }
        }

        // Resolve promotion: clear, change, or re-validate existing promotion against updated slot/guests.
        Promotion resolvedPromotion = reservation.getPromotion();
        if (Boolean.TRUE.equals(req.clearPromotion())) {
            resolvedPromotion = null;
        } else if (req.promotionId() != null) {
            resolvedPromotion = validateOptionalPromotion(
                    req.promotionId(), restaurant.getId(), newStartVn, newGuestCount);
        } else if (resolvedPromotion != null && timeOrPartyChanged) {
            if (!policyHelper.isPromotionApplicable(
                    resolvedPromotion, newStartVn.toLocalDate(), newStartVn.toLocalTime(), newGuestCount)) {
                throw new BookingException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "PROMOTION_NOT_APPLICABLE",
                        "Current promotion is no longer valid for the new time or party size. Clear or select another promotion."
                );
            }
        }

        List<ReservationTable> currentAllocations =
                reservationTableRepository.findByReservationIdWithTable(reservation.getId());
        List<ReservationTable> finalAllocations = currentAllocations;

        if (timeOrPartyChanged) {
            finalAllocations = reallocateTablesForModification(
                    restaurant,
                    reservation,
                    currentAllocations,
                    newGuestCount,
                    newStartVn,
                    newStartDate,
                    newEndDate,
                    nowDate,
                    nowPlus15Date
            );
        }

        if (req.contactName() != null && !req.contactName().isBlank()) {
            reservation.setContactName(req.contactName().trim());
        }
        if (req.contactPhone() != null && !req.contactPhone().isBlank()) {
            reservation.setContactPhone(req.contactPhone().trim());
        }
        if (req.note() != null) {
            reservation.setNote(req.note().trim().isEmpty() ? null : req.note().trim());
        }
        reservation.setPromotion(resolvedPromotion);
        reservation.setGuestCount(newGuestCount);
        reservation.setStartsAt(newStartDate);
        reservation.setEndsAt(newEndDate);
        reservation.setUpdatedAt(nowDate);

        Reservation saved = reservationRepository.save(reservation);

        ReservationStatusHistory history = new ReservationStatusHistory();
        history.setReservation(saved);
        history.setUser(saved.getUser());
        history.setActorType("CUSTOMER");
        history.setFromStatus(status);
        history.setToStatus(status);
        history.setReason("Customer modified reservation (startsAt=" + newStartVn.toOffsetDateTime()
                + ", guestCount=" + newGuestCount + ")");
        history.setChangedAt(nowDate);
        historyRepository.save(history);

        boardEventPort.publishBoardUpdated(restaurant.getId(), "RESERVATION_MODIFIED", saved.getId());
        List<ReservationItem> preorderItems = reservationItemRepository.findByReservationIdOrderByIdAsc(saved.getId());
        return ReservationResponse.from(saved, finalAllocations, preorderItems, true);
    }

    /**
     * Allows a customer to cancel their reservation with E18 deposit refund/forfeit guardrails
     * and E19 row-level pessimistic locking against concurrent staff QR check-in.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CancelReservationResponse cancelMyReservation(Long reservationId, CancelReservationRequest req) {
        Long customerId = actorPort.getCurrentUserId();
        Instant nowInstant = clock.instant();
        Date nowDate = Date.from(nowInstant);

        // E19: Lock reservation row to serialize against concurrent door check-in.
        Reservation reservation = reservationRepository.findByIdAndCustomerIdForUpdate(reservationId, customerId)
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND", "Reservation not found"));

        String status = reservation.getStatus() != null ? reservation.getStatus().toUpperCase() : "";
        if (!Set.of("CONFIRMED", "PENDING_APPROVAL", "PENDING_PAYMENT").contains(status)) {
            throw new BookingException(
                    HttpStatus.CONFLICT,
                    "INVALID_STATUS_TRANSITION",
                    "Reservation in status " + reservation.getStatus() + " cannot be cancelled"
            );
        }

        Restaurant restaurant = restaurantRepository.findById(reservation.getRestaurant().getId())
                .orElseThrow(() -> new BookingException(
                        HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", "Restaurant not found"));

        // E18: Check free_cancel_cutoff_minutes to decide REFUND_PENDING vs FORFEITED.
        Instant cutoffInstant = reservation.getStartsAt().toInstant()
                .minusSeconds(restaurant.getFreeCancelCutoffMinutes() * 60L);
        boolean freeCancellation = !nowInstant.isAfter(cutoffInstant);
        boolean hasPaidDeposit = "CONFIRMED".equals(status) && reservation.getDepositRequiredAmount() > 0L;

        String depositOutcome;
        if (!hasPaidDeposit) {
            depositOutcome = "NONE";
        } else if (freeCancellation) {
            depositOutcome = "REFUND_PENDING";
        } else {
            boolean confirmedForfeit = req != null && Boolean.TRUE.equals(req.confirmForfeitDeposit());
            if (!confirmedForfeit) {
                throw new BookingException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "LATE_CANCEL_FORFEIT_CONFIRMATION_REQUIRED",
                        "Cancelling within " + restaurant.getFreeCancelCutoffMinutes()
                                + " minutes of arrival forfeits your deposit of "
                                + reservation.getDepositRequiredAmount()
                                + " VND. Resubmit with confirmForfeitDeposit=true to proceed."
                );
            }
            depositOutcome = "FORFEITED";
        }

        String cancelReason = (req != null && req.reason() != null && !req.reason().isBlank())
                ? req.reason().trim()
                : "Cancelled by customer";

        reservation.setStatus("CANCELLED");
        reservation.setCancelledAt(nowDate);
        reservation.setCancelReason(cancelReason);
        reservation.setUpdatedAt(nowDate);
        Reservation saved = reservationRepository.save(reservation);

        ReservationStatusHistory history = new ReservationStatusHistory();
        history.setReservation(saved);
        history.setUser(saved.getUser());
        history.setActorType("CUSTOMER");
        history.setFromStatus(status);
        history.setToStatus("CANCELLED");
        history.setReason(cancelReason + " (depositOutcome=" + depositOutcome + ")");
        history.setChangedAt(nowDate);
        historyRepository.save(history);

        if (hasPaidDeposit) {
            financePort.onReservationCancelledByCustomer(
                    restaurant.getId(), saved.getId(), freeCancellation, cancelReason);
        }
        boardEventPort.publishBoardUpdated(restaurant.getId(), "RESERVATION_CANCELLED", saved.getId());

        List<ReservationTable> tables = reservationTableRepository.findByReservationIdWithTable(saved.getId());
        List<ReservationItem> preorderItems = reservationItemRepository.findByReservationIdOrderByIdAsc(saved.getId());
        return new CancelReservationResponse(
                ReservationResponse.from(saved, tables, preorderItems, true),
                freeCancellation,
                depositOutcome
        );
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
        List<ReservationItem> preorderItems = reservationItemRepository.findByReservationIdOrderByIdAsc(reservation.getId());
        return ReservationResponse.from(reservation, tables, preorderItems, true);
    }

    private List<PreparedPreorderItem> validateAndPreparePreorderItems(
            Long restaurantId,
            List<PreorderItemRequest> requestedItems
    ) {
        if (requestedItems == null || requestedItems.isEmpty()) {
            return List.of();
        }

        // Merge duplicate menuItemId entries cleanly while preserving request order.
        Map<Long, PreorderItemRequest> mergedByItemId = new LinkedHashMap<>();
        for (PreorderItemRequest item : requestedItems) {
            PreorderItemRequest existing = mergedByItemId.get(item.menuItemId());
            if (existing == null) {
                mergedByItemId.put(item.menuItemId(), item);
            } else {
                String combinedNote = combineNotes(existing.itemNote(), item.itemNote());
                mergedByItemId.put(
                        item.menuItemId(),
                        new PreorderItemRequest(item.menuItemId(), existing.quantity() + item.quantity(), combinedNote)
                );
            }
        }

        List<Long> requestedIds = new ArrayList<>(mergedByItemId.keySet());
        List<MenuItem> menuItems = menuItemRepository.findByRestaurantIdAndIdInWithCategory(restaurantId, requestedIds);
        Map<Long, MenuItem> menuById = new HashMap<>();
        for (MenuItem m : menuItems) {
            menuById.put(m.getId(), m);
        }

        List<PreparedPreorderItem> prepared = new ArrayList<>(requestedIds.size());
        for (Map.Entry<Long, PreorderItemRequest> entry : mergedByItemId.entrySet()) {
            MenuItem menuItem = menuById.get(entry.getKey());
            if (menuItem == null) {
                throw new BookingException(
                        HttpStatus.NOT_FOUND,
                        "MENU_ITEM_NOT_FOUND",
                        "Menu item " + entry.getKey() + " does not belong to this restaurant"
                );
            }
            if (menuItem.getMenuCategory() == null || !menuItem.getMenuCategory().isIsActive()) {
                throw new BookingException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "MENU_ITEM_UNAVAILABLE",
                        "Menu item '" + menuItem.getName() + "' belongs to an inactive category"
                );
            }
            if (!"AVAILABLE".equalsIgnoreCase(menuItem.getStatus())) {
                throw new BookingException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "MENU_ITEM_UNAVAILABLE",
                        "Menu item '" + menuItem.getName() + "' is currently " + menuItem.getStatus()
                );
            }
            if (!menuItem.isIsAvailablePreorder()) {
                throw new BookingException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "MENU_ITEM_NOT_PREORDERABLE",
                        "Menu item '" + menuItem.getName() + "' is not available for pre-order"
                );
            }
            String note = entry.getValue().itemNote() != null && !entry.getValue().itemNote().isBlank()
                    ? entry.getValue().itemNote().trim()
                    : null;
            prepared.add(new PreparedPreorderItem(menuItem, entry.getValue().quantity(), note));
        }
        return prepared;
    }

    private List<ReservationTable> reallocateTablesForModification(
            Restaurant restaurant,
            Reservation reservation,
            List<ReservationTable> currentAllocations,
            int newGuestCount,
            ZonedDateTime newStartVn,
            Date newStartDate,
            Date newEndDate,
            Date nowDate,
            Date nowPlus15Date
    ) {
        Long restaurantId = restaurant.getId();
        List<Long> currentTableIds = currentAllocations.stream()
                .map(rt -> rt.getDiningTable().getId())
                .sorted(Comparator.naturalOrder())
                .toList();

        // First try keeping the currently assigned table(s) if they are still active, fit newGuestCount, and have no conflict.
        if (!currentTableIds.isEmpty()) {
            List<DiningTable> lockedCurrent = tableRepository
                    .findActiveByRestaurantIdAndIdInForUpdateOrderByIdAsc(restaurantId, currentTableIds);
            if (lockedCurrent.size() == currentTableIds.size()
                    && currentTablesFitPartySize(lockedCurrent, newGuestCount)) {
                boolean conflict = reservationRepository.existsActiveConflictForTablesExcludingReservation(
                        restaurantId,
                        currentTableIds,
                        reservation.getId(),
                        newStartDate,
                        newEndDate,
                        nowDate,
                        nowPlus15Date
                );
                if (!conflict) {
                    return currentAllocations;
                }
            }
        }

        // Otherwise allocate optimal new table(s) excluding this reservation ID.
        List<DiningTable> newTables = allocateTablesWithPessimisticLock(
                restaurant,
                newGuestCount,
                newStartVn,
                newStartDate,
                newEndDate,
                nowDate,
                nowPlus15Date,
                reservation.getId()
        );

        reservationTableRepository.deleteAllByReservationId(reservation.getId());
        reservationTableRepository.flush();

        List<ReservationTable> replaced = new ArrayList<>(newTables.size());
        for (DiningTable table : newTables) {
            ReservationTable rt = new ReservationTable();
            rt.setRestaurantId(restaurantId);
            rt.setReservation(reservation);
            rt.setDiningTable(table);
            rt.setAssignedBy(null);
            replaced.add(reservationTableRepository.save(rt));
        }
        return replaced;
    }

    private boolean currentTablesFitPartySize(List<DiningTable> tables, int guestCount) {
        if (tables.size() == 1) {
            DiningTable t = tables.get(0);
            return t.getMinPartySize() <= guestCount && guestCount <= t.getCapacity();
        }
        int sumMin = tables.stream().mapToInt(DiningTable::getMinPartySize).sum();
        int sumCap = tables.stream().mapToInt(DiningTable::getCapacity).sum();
        return sumMin <= guestCount && guestCount <= sumCap;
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
            Date nowPlus15,
            Long excludeReservationId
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
            boolean conflict = hasConflict(
                    restaurantId, List.of(locked.getId()), excludeReservationId, reqStart, reqEnd, now, nowPlus15);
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
                if (excludeReservationId != null
                        && rt.getReservation() != null
                        && excludeReservationId.equals(rt.getReservation().getId())) {
                    continue;
                }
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

            List<DiningTable> lockedGroup =
                    tableRepository.findActiveByRestaurantIdAndIdInForUpdateOrderByIdAsc(restaurantId, sortedIds);
            if (lockedGroup.size() != sortedIds.size()) {
                continue;
            }

            boolean conflict = hasConflict(
                    restaurantId, sortedIds, excludeReservationId, reqStart, reqEnd, now, nowPlus15);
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

    private boolean hasConflict(
            Long restaurantId,
            List<Long> tableIds,
            Long excludeReservationId,
            Date reqStart,
            Date reqEnd,
            Date now,
            Date nowPlus15
    ) {
        if (excludeReservationId == null) {
            return reservationRepository.existsActiveConflictForTables(
                    restaurantId, tableIds, reqStart, reqEnd, now, nowPlus15);
        }
        return reservationRepository.existsActiveConflictForTablesExcludingReservation(
                restaurantId, tableIds, excludeReservationId, reqStart, reqEnd, now, nowPlus15);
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

    private static String combineNotes(String first, String second) {
        String a = first == null ? "" : first.trim();
        String b = second == null ? "" : second.trim();
        if (a.isEmpty()) return b.isEmpty() ? null : b;
        if (b.isEmpty()) return a;
        return a + "; " + b;
    }
}
