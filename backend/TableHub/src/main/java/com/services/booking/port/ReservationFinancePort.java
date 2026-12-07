package com.services.booking.port;

/**
 * Port for triggering deposit release, refund, or forfeiture in K5's Finance/Ledger module (P3-T3).
 */
public interface ReservationFinancePort {

    void onReservationCompleted(Long restaurantId, Long reservationId);

    void onReservationCancelledByRestaurant(Long restaurantId, Long reservationId, String reason);

    void onReservationCancelledByCustomer(
            Long restaurantId,
            Long reservationId,
            boolean freeCancellation,
            String reason
    );

    void onReservationRejected(Long restaurantId, Long reservationId, String reason);

    void onReservationNoShow(Long restaurantId, Long reservationId);

    void onReservationPaymentExpired(Long restaurantId, Long reservationId);
}
