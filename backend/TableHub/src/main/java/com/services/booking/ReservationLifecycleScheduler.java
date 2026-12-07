package com.services.booking;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled jobs for automatic payment hold expiry (E13, every 1 min)
 * and overdue NO_SHOW transition (E21, every 15 min).
 */
@Component
@ConditionalOnProperty(name = "tablehub.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ReservationLifecycleScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReservationLifecycleScheduler.class);

    private final ReservationLifecycleService lifecycleService;

    public ReservationLifecycleScheduler(ReservationLifecycleService lifecycleService) {
        this.lifecycleService = lifecycleService;
    }

    @Scheduled(fixedDelayString = "${tablehub.scheduling.expire-pending-ms:60000}")
    public void runExpirePendingPaymentsJob() {
        int expiredCount = lifecycleService.expirePendingPaymentReservations();
        if (expiredCount > 0) {
            log.info("[Scheduler] Expired {} overdue PENDING_PAYMENT reservation(s)", expiredCount);
        }
    }

    @Scheduled(fixedDelayString = "${tablehub.scheduling.auto-no-show-ms:900000}")
    public void runAutoNoShowJob() {
        int noShowCount = lifecycleService.autoMarkOverdueConfirmedAsNoShow();
        if (noShowCount > 0) {
            log.info("[Scheduler] Auto-marked {} overdue CONFIRMED reservation(s) as NO_SHOW", noShowCount);
        }
    }
}
