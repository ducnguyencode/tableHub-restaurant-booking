package com.services.booking.port;

import com.services.booking.BookingTime;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.util.Optional;

/**
 * Default beans allowing the Booking Engine (K3) to boot and run cleanly
 * before K1 (Security/WebSocket) and K5 (Finance/Ledger) wire their production implementations.
 */
@Configuration
public class BookingDefaultPortsConfig {

    private static final Logger log = LoggerFactory.getLogger(BookingDefaultPortsConfig.class);

    public static final String DEV_USER_ID_HEADER = "X-User-Id";

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    public Clock bookingClock() {
        return Clock.system(BookingTime.VN_ZONE);
    }

    @Bean
    @ConditionalOnMissingBean(BookingActorPort.class)
    public BookingActorPort defaultBookingActorPort() {
        return new BookingActorPort() {
            @Override
            public Long getCurrentUserId() {
                return resolveUserIdFromHeader().orElse(1L);
            }

            @Override
            public Optional<Long> getOptionalCurrentUserId() {
                return resolveUserIdFromHeader();
            }

            private Optional<Long> resolveUserIdFromHeader() {
                if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
                    return Optional.empty();
                }
                HttpServletRequest request = attrs.getRequest();
                String header = request.getHeader(DEV_USER_ID_HEADER);
                if (header == null || header.isBlank()) {
                    return Optional.empty();
                }
                try {
                    return Optional.of(Long.parseLong(header.trim()));
                } catch (NumberFormatException ex) {
                    return Optional.empty();
                }
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean(RealtimeBoardEventPort.class)
    public RealtimeBoardEventPort defaultRealtimeBoardEventPort() {
        return (restaurantId, eventType, reservationId) -> log.info(
                "[BoardEventStub] topic=/topic/restaurants/{}/board event={} reservationId={}",
                restaurantId, eventType, reservationId
        );
    }

    @Bean
    @ConditionalOnMissingBean(ReservationFinancePort.class)
    public ReservationFinancePort defaultReservationFinancePort() {
        return new ReservationFinancePort() {
            @Override
            public void onReservationCompleted(Long restaurantId, Long reservationId) {
                log.info("[FinanceStub] Release deposit to ledger for restaurant={} reservation={}",
                        restaurantId, reservationId);
            }

            @Override
            public void onReservationCancelledByRestaurant(Long restaurantId, Long reservationId, String reason) {
                log.info("[FinanceStub] Trigger 100% deposit refund (restaurant cancelled) restaurant={} reservation={} reason={}",
                        restaurantId, reservationId, reason);
            }

            @Override
            public void onReservationCancelledByCustomer(
                    Long restaurantId,
                    Long reservationId,
                    boolean freeCancellation,
                    String reason
            ) {
                log.info("[FinanceStub] Customer cancelled restaurant={} reservation={} outcome={} reason={}",
                        restaurantId, reservationId, freeCancellation ? "REFUND_PENDING" : "FORFEITED", reason);
            }

            @Override
            public void onReservationRejected(Long restaurantId, Long reservationId, String reason) {
                log.info("[FinanceStub] Trigger 100% deposit refund (restaurant rejected) restaurant={} reservation={} reason={}",
                        restaurantId, reservationId, reason);
            }

            @Override
            public void onReservationNoShow(Long restaurantId, Long reservationId) {
                log.info("[FinanceStub] Forfeit deposit to restaurant ledger (NO_SHOW) restaurant={} reservation={}",
                        restaurantId, reservationId);
            }

            @Override
            public void onReservationPaymentExpired(Long restaurantId, Long reservationId) {
                log.info("[FinanceStub] Mark pending deposit payment EXPIRED for restaurant={} reservation={}",
                        restaurantId, reservationId);
            }
        };
    }
}
