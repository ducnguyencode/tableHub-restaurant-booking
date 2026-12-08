package com.services.notification;

import com.common.AfterCommit;
import com.common.ApiException;
import com.dto.PageResponse;
import com.dto.me.MarkNotificationsReadRequest;
import com.dto.me.NotificationResponse;
import com.entities.Notification;
import com.entities.Reservation;
import com.entities.Restaurant;
import com.entities.User;
import com.repositories.NotificationRepository;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository repository;
    private final EntityManager entityManager;
    private final SimpMessagingTemplate messagingTemplate;
    private final PushDispatcher pushDispatcher;

    public NotificationService(NotificationRepository repository, EntityManager entityManager,
                               SimpMessagingTemplate messagingTemplate, PushDispatcher pushDispatcher) {
        this.repository = repository;
        this.entityManager = entityManager;
        this.messagingTemplate = messagingTemplate;
        this.pushDispatcher = pushDispatcher;
    }

    @Transactional
    public NotificationResponse notifyUser(Long userId, String type, String title, String body,
                                           Long restaurantId, Long reservationId) {
        Notification notification = new Notification(
            entityManager.getReference(User.class, userId), type, title, body, false, new Date());
        if (restaurantId != null) {
            notification.setRestaurant(entityManager.getReference(Restaurant.class, restaurantId));
        }
        if (reservationId != null) {
            notification.setReservation(entityManager.getReference(Reservation.class, reservationId));
        }
        Notification saved = repository.save(notification);

        NotificationResponse response = NotificationResponse.from(saved);
        Map<String, String> pushData = new HashMap<>();
        pushData.put("notificationId", String.valueOf(saved.getId()));
        pushData.put("type", type);
        if (restaurantId != null) {
            pushData.put("restaurantId", String.valueOf(restaurantId));
        }
        if (reservationId != null) {
            pushData.put("reservationId", String.valueOf(reservationId));
        }

        // only notify clients once the data is really committed
        AfterCommit.run(() -> {
            try {
                messagingTemplate.convertAndSendToUser(String.valueOf(userId), "/queue/notifications", response);
            } catch (RuntimeException e) {
                log.warn("WebSocket delivery failed for user {}: {}", userId, e.getMessage());
            }
            pushDispatcher.dispatch(userId, title, body, pushData);
        });
        return response;
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationResponse> list(Long userId, boolean unreadOnly, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100));
        Page<Notification> result = unreadOnly
            ? repository.findUnreadByUserId(userId, pageable)
            : repository.findAllByUserId(userId, pageable);
        return PageResponse.from(result, NotificationResponse::from);
    }

    @Transactional
    public int markRead(Long userId, MarkNotificationsReadRequest request) {
        if (!request.hasTarget()) {
            throw ApiException.badRequest("NOTHING_TO_MARK", "Provide a non-empty 'ids' list or set 'all' to true");
        }
        return request.all() ? repository.markAllRead(userId) : repository.markRead(userId, request.ids());
    }
}
