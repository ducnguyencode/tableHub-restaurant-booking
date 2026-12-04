package com.services.operations.port;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Fallback bean that lets the application boot before K3 (Booking Engine) provides the real
 * ReservationImpactPort. Delete it once K3's implementation is merged.
 * RestaurantAccessPort and NotificationMailPort are implemented by K1 (see services.access and services.mail).
 */
@Configuration
public class OperationsDefaultPortsConfig {

    @Bean
    @ConditionalOnMissingBean(ReservationImpactPort.class)
    public ReservationImpactPort defaultReservationImpactPort() {
        return new ReservationImpactPort() {
            @Override
            public boolean hasActiveCheckedInOnTable(Long restaurantId, Long tableId) {
                return false;
            }

            @Override
            public long countFutureConfirmedConflictingTable(Long restaurantId, Long tableId, int newCapacity, boolean willDisable) {
                return 0;
            }

            @Override
            public long countFutureConfirmedOutsideShift(Long restaurantId, int dayOfWeek, LocalTime newOpensAt, LocalTime newClosesAt) {
                return 0;
            }

            @Override
            public long countFutureConfirmedOnDate(Long restaurantId, LocalDate specificDate) {
                return 0;
            }
        };
    }
}
