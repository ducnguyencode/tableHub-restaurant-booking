package com.services.access;

import com.common.ApiException;
import com.entities.Restaurant;
import com.repositories.RestaurantRepository;
import com.security.AuthenticatedUser;
import com.security.MemberRole;
import com.security.RestaurantSecurityGuard;
import com.services.operations.port.RestaurantAccessPort;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

@Component
public class RestaurantAccessPortImpl implements RestaurantAccessPort {

    private final EntityManager entityManager;
    private final RestaurantSecurityGuard guard;
    private final RestaurantRepository restaurants;

    public RestaurantAccessPortImpl(EntityManager entityManager, RestaurantSecurityGuard guard,
                                    RestaurantRepository restaurants) {
        this.entityManager = entityManager;
        this.guard = guard;
        this.restaurants = restaurants;
    }

    @Override
    public boolean isRestaurantActive(Long restaurantId) {
        Restaurant restaurant = entityManager.find(Restaurant.class, restaurantId);
        return restaurant != null && "ACTIVE".equalsIgnoreCase(restaurant.getStatus());
    }

    @Override
    public void lockRestaurantForUpdate(Long restaurantId) {
        restaurants.findForUpdate(restaurantId)
            .orElseThrow(() -> ApiException.notFound("RESTAURANT_NOT_FOUND", "Restaurant not found"));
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
