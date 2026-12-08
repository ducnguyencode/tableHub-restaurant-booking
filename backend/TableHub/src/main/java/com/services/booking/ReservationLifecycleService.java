package com.services.booking;

import com.entities.Reservation;
import com.entities.ReservationStatusHistory;
import com.entities.User;
import com.repositories.booking.BookingUserRepository;
import com.repositories.booking.ReservationRepository;
import com.repositories.booking.ReservationStatusHistoryRepository;
import com.services.booking.port.RealtimeBoardEventPort;
import com.services.booking.port.ReservationFinancePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * Executes automated booking lifecycle sweeps (P3-T2):
 * - E13: Expire unpaid PENDING_PAYMENT holds after 15 minutes (every 1 minute).
 * - E21: Auto-mark overdue CONFIRMED reservations as NO_SHOW after 45 minutes (every 15 minutes).
 *
 * Each reservation is locked with FOR UPDATE in an isolated REQUIRES_NEW READ_COMMITTED transaction
 * so a single contended row (e.g., concurrent payment webhook or door check-in) never blocks the batch.
 */
@Service
public class ReservationLifecycleService {

    public static final long AUTO_NO_SHOW_OVERDUE_MINUTES = 45L;

    private static final Logger log = LoggerFactory.getLogger(ReservationLifecycleService.class);

    private final ReservationRepository reservationRepository;
    private final ReservationStatusHistoryRepository historyRepository;
    private final BookingUserRepository userRepository;
    private final RealtimeBoardEventPort boardEventPort;
    private final ReservationFinancePort financePort;
    private final TransactionTemplate requiresNewTx;
    private final Clock clock;

    public ReservationLifecycleService(
            ReservationRepository reservationRepository,
            ReservationStatusHistoryRepository historyRepository,
            BookingUserRepository userRepository,
            RealtimeBoardEventPort boardEventPort,
            ReservationFinancePort financePort,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.reservationRepository = reservationRepository;
        this.historyRepository = historyRepository;
        this.userRepository = userRepository;
        this.boardEventPort = boardEventPort;
        this.financePort = financePort;
        this.clock = clock;

        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.requiresNewTx = template;
    }

    /**
     * Transitions expired PENDING_PAYMENT reservations to EXPIRED and logs SYSTEM history (E13).
     */
    public int expirePendingPaymentReservations() {
        Instant nowInstant = clock.instant();
        List<Long> candidateIds = reservationRepository.findExpiredPendingPaymentIds(Date.from(nowInstant));
        int processed = 0;

        for (Long reservationId : candidateIds) {
            try {
                Boolean expired = requiresNewTx.execute(status -> expireSingleReservation(reservationId, nowInstant));
                if (Boolean.TRUE.equals(expired)) {
                    processed++;
                }
            } catch (Exception ex) {
                log.warn("Failed to expire pending-payment reservation {}: {}", reservationId, ex.getMessage());
            }
        }
        return processed;
    }

    /**
     * Transitions overdue CONFIRMED reservations (starts_at + 45m <= NOW) to NO_SHOW,
     * updates customer's no_show_count_30d / force_deposit_flag (E12), and logs SYSTEM history (E21).
     */
    public int autoMarkOverdueConfirmedAsNoShow() {
        Instant nowInstant = clock.instant();
        Instant cutoffInstant = nowInstant.minusSeconds(AUTO_NO_SHOW_OVERDUE_MINUTES * 60L);
        List<Long> candidateIds = reservationRepository.findOverdueConfirmedForAutoNoShowIds(Date.from(cutoffInstant));
        int processed = 0;

        for (Long reservationId : candidateIds) {
            try {
                Boolean marked = requiresNewTx.execute(
                        status -> markSingleOverdueAsNoShow(reservationId, nowInstant, cutoffInstant));
                if (Boolean.TRUE.equals(marked)) {
                    processed++;
                }
            } catch (Exception ex) {
                log.warn("Failed to auto-mark reservation {} as NO_SHOW: {}", reservationId, ex.getMessage());
            }
        }
        return processed;
    }

    private boolean expireSingleReservation(Long reservationId, Instant nowInstant) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId).orElse(null);
        if (reservation == null
                || !"PENDING_PAYMENT".equalsIgnoreCase(reservation.getStatus())
                || reservation.getPaymentExpiresAt() == null
                || reservation.getPaymentExpiresAt().toInstant().isAfter(nowInstant)) {
            return false;
        }

        Date nowDate = Date.from(nowInstant);
        Long restaurantId = reservation.getRestaurant().getId();

        reservation.setStatus("EXPIRED");
        reservation.setUpdatedAt(nowDate);
        reservationRepository.save(reservation);

        ReservationStatusHistory history = new ReservationStatusHistory();
        history.setReservation(reservation);
        history.setUser(null);
        history.setActorType("SYSTEM");
        history.setFromStatus("PENDING_PAYMENT");
        history.setToStatus("EXPIRED");
        history.setReason("Payment window expired (15 minutes)");
        history.setChangedAt(nowDate);
        historyRepository.save(history);

        financePort.onReservationPaymentExpired(restaurantId, reservation.getId());
        boardEventPort.publishBoardUpdated(restaurantId, "RESERVATION_EXPIRED", reservation.getId());
        return true;
    }

    private boolean markSingleOverdueAsNoShow(Long reservationId, Instant nowInstant, Instant cutoffInstant) {
        Reservation reservation = reservationRepository.findByIdForUpdate(reservationId).orElse(null);
        if (reservation == null
                || !"CONFIRMED".equalsIgnoreCase(reservation.getStatus())
                || reservation.getStartsAt().toInstant().isAfter(cutoffInstant)) {
            return false;
        }

        Date nowDate = Date.from(nowInstant);
        Long restaurantId = reservation.getRestaurant().getId();

        reservation.setStatus("NO_SHOW");
        reservation.setUpdatedAt(nowDate);
        reservationRepository.save(reservation);

        // E12: Increment customer's 30-day no-show counter and enforce mandatory deposit at >= 3.
        if (reservation.getUser() != null) {
            User customer = userRepository.findByIdForUpdate(reservation.getUser().getId()).orElse(null);
            if (customer != null) {
                int updatedCount = customer.getNoShowCount30d() + 1;
                customer.setNoShowCount30d(updatedCount);
                if (updatedCount >= BookingPolicyHelper.NO_SHOW_FORCE_DEPOSIT_THRESHOLD) {
                    customer.setForceDepositFlag(true);
                }
                customer.setUpdatedAt(nowDate);
                userRepository.save(customer);
            }
        }

        ReservationStatusHistory history = new ReservationStatusHistory();
        history.setReservation(reservation);
        history.setUser(null);
        history.setActorType("SYSTEM");
        history.setFromStatus("CONFIRMED");
        history.setToStatus("NO_SHOW");
        history.setReason("Automatically marked NO_SHOW after " + AUTO_NO_SHOW_OVERDUE_MINUTES
                + " minutes past scheduled start time");
        history.setChangedAt(nowDate);
        historyRepository.save(history);

        financePort.onReservationNoShow(restaurantId, reservation.getId());
        boardEventPort.publishBoardUpdated(restaurantId, "RESERVATION_AUTO_NO_SHOW", reservation.getId());
        return true;
    }
}
