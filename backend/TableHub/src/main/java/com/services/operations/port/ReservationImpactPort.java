package com.services.operations.port;

import java.time.LocalDate;
import java.util.List;
import java.time.OffsetDateTime;
import java.time.LocalTime;

/**
 * Port for communicating with the Booking module (K3) to check impacted future
 * reservations (rules E05, E27) before modifying tables or schedules.
 */
public interface ReservationImpactPort {

    boolean hasActiveCheckedInOnTable(Long restaurantId, Long tableId);

    long countFutureConfirmedConflictingTable(Long restaurantId, Long tableId, int newCapacity, boolean willDisable);

    long countFutureConfirmedOutsideShift(Long restaurantId, int dayOfWeek, LocalTime newOpensAt, LocalTime newClosesAt);

    long countFutureConfirmedOnDate(Long restaurantId, LocalDate specificDate);

    /** A future booking that a sudden closure would cancel (rule E05). */
    record ImpactedReservation(
        Long id,
        String bookingCode,
        String contactName,
        int guestCount,
        OffsetDateTime startsAt,
        String status,
        long depositRequiredAmount,
        Long customerId
    ) {}

    /** Future active bookings (pending or confirmed) that start on the given date. */
    default List<ImpactedReservation> listFutureActiveOnDate(Long restaurantId, LocalDate specificDate) {
        return List.of();
    }

    /**
     * Cancels one booking because the restaurant closes that day. The booking module records the
     * history, releases the tables and asks the finance module for a full deposit refund.
     */
    default void cancelForClosure(Long restaurantId, Long reservationId, String reason) {
        throw new UnsupportedOperationException("Booking module is not available");
    }
}
