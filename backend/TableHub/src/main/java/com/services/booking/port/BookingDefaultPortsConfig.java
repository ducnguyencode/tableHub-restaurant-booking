package com.services.booking.port;

import com.services.booking.BookingTime;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.util.Optional;

/**
 * Default beans allowing the Booking Engine (K3) to boot and run cleanly
 * before K1 wires the production JWT Security context.
 */
@Configuration
public class BookingDefaultPortsConfig {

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
}
