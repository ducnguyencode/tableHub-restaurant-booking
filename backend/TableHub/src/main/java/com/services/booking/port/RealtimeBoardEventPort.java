package com.services.booking.port;

/**
 * Port for publishing realtime floor-plan updates to K1's WebSocket STOMP topic
 * (/topic/restaurants/{restaurantId}/board).
 */
public interface RealtimeBoardEventPort {

    void publishBoardUpdated(Long restaurantId, String eventType, Long reservationId);
}
