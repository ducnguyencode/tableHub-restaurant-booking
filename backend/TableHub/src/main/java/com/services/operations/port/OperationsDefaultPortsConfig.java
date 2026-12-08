package com.services.operations.port;

import com.entities.Restaurant;
import com.repositories.RestaurantRepository;
import com.repositories.operations.RestaurantMemberRepository;
import com.services.booking.port.BookingActorPort;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Fallback beans allowing Spring Boot to boot cleanly before K1 (Security/Mail)
 * and K3 (Booking Engine) register their production implementations.
 */
@Configuration
public class OperationsDefaultPortsConfig {

    private static final Logger log = LoggerFactory.getLogger(OperationsDefaultPortsConfig.class);

    @Bean
    @ConditionalOnMissingBean(RestaurantAccessPort.class)
    public RestaurantAccessPort defaultRestaurantAccessPort(
        EntityManager entityManager,
        RestaurantMemberRepository memberRepository,
        RestaurantRepository restaurants,
        BookingActorPort actor
    ) {
        return new RestaurantAccessPort() {
            @Override
            public boolean isRestaurantActive(Long restaurantId) {
                Restaurant restaurant = entityManager.find(Restaurant.class, restaurantId);
                return restaurant != null && "ACTIVE".equalsIgnoreCase(restaurant.getStatus());
            }

            @Override
            public void lockRestaurantForUpdate(Long restaurantId) {
                restaurants.findForUpdate(restaurantId).orElseThrow(() ->
                    new OperationsException(HttpStatus.NOT_FOUND, "RESTAURANT_NOT_FOUND", "Restaurant not found"));
            }

            @Override
            public boolean isUserOwner(Long restaurantId, Long userId) {
                return memberRepository.findByRestaurantIdAndUserId(restaurantId, userId)
                    .map(m -> "ACTIVE".equalsIgnoreCase(m.getStatus()) && "OWNER".equalsIgnoreCase(m.getMemberRole()))
                    .orElse(false);
            }

            @Override
            public boolean isUserStaffOrOwner(Long restaurantId, Long userId) {
                return memberRepository.findByRestaurantIdAndUserId(restaurantId, userId)
                    .map(m -> "ACTIVE".equalsIgnoreCase(m.getStatus())
                        && ("OWNER".equalsIgnoreCase(m.getMemberRole()) || "STAFF".equalsIgnoreCase(m.getMemberRole())))
                    .orElse(false);
            }

            @Override
            public Long getCurrentUserId() {
                return actor.getOptionalCurrentUserId().orElseThrow(() ->
                    new OperationsException(HttpStatus.UNAUTHORIZED, "SIGN_IN_REQUIRED", "Please sign in."));
            }
        };
    }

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

    @Bean
    @ConditionalOnMissingBean(NotificationMailPort.class)
    public NotificationMailPort defaultNotificationMailPort() {
        return (toEmail, restaurantId, invitedRole, rawToken) ->
            log.info("[MailStub] Staff invitation sent to {} for restaurant={} role={} token={}",
                toEmail, restaurantId, invitedRole, rawToken);
    }
}
