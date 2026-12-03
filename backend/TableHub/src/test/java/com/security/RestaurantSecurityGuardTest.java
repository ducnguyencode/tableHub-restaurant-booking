package com.security;

import com.common.ApiException;
import com.repositories.RestaurantMembershipRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RestaurantSecurityGuardTest {

    private RestaurantMembershipRepository memberships;
    private RestaurantSecurityGuard guard;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        memberships = mock(RestaurantMembershipRepository.class);
        guard = new RestaurantSecurityGuard(memberships);
    }

    @Test
    void ownerSatisfiesOwnerAndStaff() {
        when(memberships.findActiveRole(10L, 1L)).thenReturn(Optional.of("OWNER"));
        assertTrue(guard.hasRole(1L, 10L, MemberRole.OWNER));
        assertTrue(guard.hasRole(1L, 10L, MemberRole.STAFF));
    }

    @Test
    void staffSatisfiesOnlyStaff() {
        when(memberships.findActiveRole(10L, 1L)).thenReturn(Optional.of("STAFF"));
        assertFalse(guard.hasRole(1L, 10L, MemberRole.OWNER));
        assertTrue(guard.hasRole(1L, 10L, MemberRole.STAFF));
    }

    @Test
    void nonMemberIsDenied() {
        when(memberships.findActiveRole(10L, 1L)).thenReturn(Optional.empty());
        assertFalse(guard.hasRole(1L, 10L, MemberRole.STAFF));
    }

    @Test
    void membershipInAnotherRestaurantDoesNotCount() {
        when(memberships.findActiveRole(10L, 1L)).thenReturn(Optional.of("OWNER"));
        when(memberships.findActiveRole(11L, 1L)).thenReturn(Optional.empty());
        assertFalse(guard.hasRole(1L, 11L, MemberRole.STAFF));
    }

    @Test
    void nullIdsAreDenied() {
        assertFalse(guard.hasRole(null, 10L, MemberRole.STAFF));
        assertFalse(guard.hasRole(1L, null, MemberRole.STAFF));
    }

    @Test
    void requireReturns401WhenAnonymous() {
        ApiException ex = assertThrows(ApiException.class, () -> guard.require(10L, MemberRole.STAFF));
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatus());
    }
}
