package com.security;

import com.common.ApiException;
import com.repositories.RestaurantMembershipRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component("restaurantGuard")
public class RestaurantSecurityGuard {

    private final RestaurantMembershipRepository memberships;

    public RestaurantSecurityGuard(RestaurantMembershipRepository memberships) {
        this.memberships = memberships;
    }

    // always reads restaurant_member from the DB, never from the JWT (E29)
    public boolean hasRole(Long userId, Long restaurantId, MemberRole required) {
        if (userId == null || restaurantId == null) {
            return false;
        }
        Optional<String> actual = memberships.findActiveRole(restaurantId, userId);
        if (actual.isEmpty()) {
            return false;
        }
        return required == MemberRole.STAFF || "OWNER".equalsIgnoreCase(actual.get());
    }

    public boolean isOwner(Long restaurantId) {
        AuthenticatedUser user = currentUser();
        return user != null && hasRole(user.getId(), restaurantId, MemberRole.OWNER);
    }

    public boolean isStaffOrOwner(Long restaurantId) {
        AuthenticatedUser user = currentUser();
        return user != null && hasRole(user.getId(), restaurantId, MemberRole.STAFF);
    }

    public void require(Long restaurantId, MemberRole required) {
        AuthenticatedUser user = currentUser();
        if (user == null) {
            throw ApiException.unauthorized("UNAUTHORIZED", "Authentication is required");
        }
        if (!hasRole(user.getId(), restaurantId, required)) {
            throw ApiException.forbidden("FORBIDDEN", "You do not have access to this restaurant");
        }
    }

    public static AuthenticatedUser currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        return null;
    }
}
