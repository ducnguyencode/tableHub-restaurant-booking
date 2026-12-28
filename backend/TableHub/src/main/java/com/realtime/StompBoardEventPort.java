package com.realtime;

import com.services.booking.port.RealtimeBoardEventPort;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import org.springframework.stereotype.Component;

/**
 * Sends board changes (reservations, tables, waitlist) to /topic/restaurants/{id}/board so the
 * live board on Web and Flutter refreshes without polling. Replaces the logging stub in
 * BookingDefaultPortsConfig.
 */
@Component
public class StompBoardEventPort implements RealtimeBoardEventPort {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    public record BoardEvent(String type, Long restaurantId, Long reservationId, OffsetDateTime at) {}

    private final BoardEventPublisher publisher;

    public StompBoardEventPort(BoardEventPublisher publisher) {
        this.publisher = publisher;
    }

    @Override
    public void publishBoardUpdated(Long restaurantId, String eventType, Long reservationId) {
        publisher.publish(restaurantId,
            new BoardEvent(eventType, restaurantId, reservationId, OffsetDateTime.now(VN_ZONE)));
    }
}
