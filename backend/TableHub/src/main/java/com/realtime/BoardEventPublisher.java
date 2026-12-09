package com.realtime;

import com.common.AfterCommit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

// K3/K4: call publish(...) whenever a reservation, table or waitlist entry changes.
// Inside a transaction the event is sent only after commit. The payload is any JSON-serializable object.
@Component
public class BoardEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(BoardEventPublisher.class);

    private final SimpMessagingTemplate messagingTemplate;

    public BoardEventPublisher(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    public void publish(Long restaurantId, Object event) {
        AfterCommit.run(() -> {
            try {
                messagingTemplate.convertAndSend(topic(restaurantId), event);
            } catch (RuntimeException e) {
                log.warn("Board event delivery failed for restaurant {}: {}", restaurantId, e.getMessage());
            }
        });
    }

    public static String topic(Long restaurantId) {
        return "/topic/restaurants/" + restaurantId + "/board";
    }
}
