package com.services.booking.port;

import java.util.Optional;

/**
 * Port for resolving the authenticated actor (CUSTOMER) from the Security module (K1).
 */
public interface BookingActorPort {

    /**
     * Returns the authenticated user's ID, or throws UNAUTHORIZED if not logged in.
     */
    Long getCurrentUserId();

    /**
     * Returns the authenticated user's ID if present (e.g., for public availability checks).
     */
    Optional<Long> getOptionalCurrentUserId();
}
