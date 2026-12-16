package com.activityreservation.notification;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class UserNotificationService {

    private final JdbcTemplate jdbcTemplate;

    public UserNotificationService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(readOnly = true)
    public List<NotificationDtos.NotificationView> list(String recipientId) {
        return jdbcTemplate.query(
                """
                SELECT id, event_type, title, body,
                       related_application_id, read_at, created_at
                FROM user_notification
                WHERE recipient_id = ?
                ORDER BY created_at DESC, id DESC
                LIMIT 100
                """,
                (resultSet, rowNumber) -> notificationView(resultSet),
                recipientId
        );
    }

    @Transactional(readOnly = true)
    public long unreadCount(String recipientId) {
        Long count = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM user_notification
                WHERE recipient_id = ?
                  AND read_at IS NULL
                """,
                Long.class,
                recipientId
        );
        return count == null ? 0 : count;
    }

    @Transactional
    public void markRead(String recipientId, UUID notificationId) {
        jdbcTemplate.update(
                """
                UPDATE user_notification
                SET read_at = CURRENT_TIMESTAMP
                WHERE id = ?
                  AND recipient_id = ?
                  AND read_at IS NULL
                """,
                notificationId,
                recipientId
        );
    }

    @Transactional
    public void markAllRead(String recipientId) {
        jdbcTemplate.update(
                """
                UPDATE user_notification
                SET read_at = CURRENT_TIMESTAMP
                WHERE recipient_id = ?
                  AND read_at IS NULL
                """,
                recipientId
        );
    }

    private NotificationDtos.NotificationView notificationView(ResultSet resultSet)
            throws SQLException {
        OffsetDateTime createdAt = resultSet.getObject("created_at", OffsetDateTime.class);
        OffsetDateTime readAt = resultSet.getObject("read_at", OffsetDateTime.class);
        return new NotificationDtos.NotificationView(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("event_type"),
                resultSet.getString("title"),
                resultSet.getString("body"),
                resultSet.getObject("related_application_id", UUID.class),
                readAt != null,
                createdAt == null ? Instant.EPOCH : createdAt.toInstant()
        );
    }
}
