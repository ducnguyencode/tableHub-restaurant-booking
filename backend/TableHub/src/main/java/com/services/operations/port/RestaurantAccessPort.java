package com.services.operations.port;

/**
 * Port for communicating with Account/Restaurant modules (K1 & K2)
 * to verify restaurant status and member permissions.
 */
public interface RestaurantAccessPort {

    boolean isRestaurantActive(Long restaurantId);

    void lockRestaurantForUpdate(Long restaurantId);

    boolean isUserOwner(Long restaurantId, Long userId);

    boolean isUserStaffOrOwner(Long restaurantId, Long userId);

    Long getCurrentUserId();
}
