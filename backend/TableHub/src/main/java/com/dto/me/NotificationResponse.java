package com.dto.me;

import com.common.AppTime;
import com.entities.Notification;

import java.time.OffsetDateTime;

public record NotificationResponse(
    Long id,
    String type,
    String title,
    String body,
    Long restaurantId,
    Long reservationId,
    boolean read,
    OffsetDateTime createdAt
) {
    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(
            n.getId(),
            n.getType(),
            n.getTitle(),
            n.getBody(),
            n.getRestaurant() != null ? n.getRestaurant().getId() : null,
            n.getReservation() != null ? n.getReservation().getId() : null,
            n.isIsRead(),
            AppTime.toOffset(n.getCreatedAt())
        );
    }
}
