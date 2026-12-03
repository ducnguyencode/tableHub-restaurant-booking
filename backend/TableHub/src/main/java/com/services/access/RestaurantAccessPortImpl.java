package com.services.access;

import com.common.ApiException;
import com.entities.Restaurant;
import com.security.AuthenticatedUser;
import com.security.MemberRole;
import com.security.RestaurantSecurityGuard;
import com.services.operations.port.RestaurantAccessPort;
import jakarta.persistence.EntityManager;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class RestaurantAccessPortImpl implements RestaurantAccessPort {

    private final EntityManager entityManager;
    private final RestaurantSecurityGuard guard;

    public RestaurantAccessPortImpl(EntityManager entityManager, RestaurantSecurityGuard guard) {
        this.entityManager = entityManager;
        this.guard = guard;
    }

    @Override
    public boolean isRestaurantActive(Long restaurantId) {
        Restaurant restaurant = entityManager.find(Restaurant.class, restaurantId);
        return restaurant != null && "ACTIVE".equalsIgnoreCase(restaurant.getStatus());
    }

    @Override
    public boolean isUserOwner(Long restaurantId, Long userId) {
        return guard.hasRole(userId, restaurantId, MemberRole.OWNER);
    }

    @Override
    public boolean isUserStaffOrOwner(Long restaurantId, Long userId) {
        return guard.hasRole(userId, restaurantId, MemberRole.STAFF);
    }

    @Override
    public Long getCurrentUserId() {
        AuthenticatedUser user = RestaurantSecurityGuard.currentUser();
        if (user == null) {
            throw ApiException.unauthorized("UNAUTHORIZED", "Authentication is required");
        }
        return user.getId();
    }
}
