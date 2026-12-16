package com.activityreservation.notification;

import java.time.Instant;
import java.util.UUID;

public final class NotificationDtos {

    private NotificationDtos() {
    }

    public record NotificationView(
            UUID id,
            String eventType,
            String title,
            String body,
            UUID relatedApplicationId,
            boolean read,
            Instant createdAt
    ) {
    }

    public record UnreadCountView(long unreadCount) {
    }
}
