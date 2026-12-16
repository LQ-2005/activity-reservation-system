package com.activityreservation.notification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class NotificationDispatchService {

    private static final int MAX_BATCH_SIZE = 50;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final int maxAttempts;

    public NotificationDispatchService(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            @Value("${app.notification.max-attempts:5}") int maxAttempts
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.maxAttempts = Math.max(1, maxAttempts);
    }

    public int dispatchPending() {
        int delivered = 0;
        for (int index = 0; index < MAX_BATCH_SIZE; index++) {
            OutboxRow event = transactionTemplate.execute(status -> claimNext());
            if (event == null) {
                break;
            }
            try {
                transactionTemplate.executeWithoutResult(status -> deliver(event));
                delivered++;
            } catch (RuntimeException exception) {
                transactionTemplate.executeWithoutResult(status ->
                        markFailed(event, exception)
                );
            }
        }
        return delivered;
    }

    private OutboxRow claimNext() {
        List<OutboxRow> rows = jdbcTemplate.query(
                """
                SELECT id, aggregate_type, aggregate_id, event_type, recipient_id,
                       payload::text AS payload, attempts
                FROM notification_outbox
                WHERE status IN ('PENDING', 'FAILED', 'PROCESSING')
                  AND attempts < ?
                  AND available_at <= CURRENT_TIMESTAMP
                ORDER BY created_at, id
                LIMIT 1
                FOR UPDATE SKIP LOCKED
                """,
                (resultSet, rowNumber) -> new OutboxRow(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("aggregate_type"),
                        resultSet.getObject("aggregate_id", UUID.class),
                        resultSet.getString("event_type"),
                        resultSet.getString("recipient_id"),
                        resultSet.getString("payload"),
                        resultSet.getInt("attempts") + 1
                ),
                maxAttempts
        );
        if (rows.isEmpty()) {
            return null;
        }
        OutboxRow event = rows.get(0);
        jdbcTemplate.update(
                """
                UPDATE notification_outbox
                SET status = 'PROCESSING',
                    attempts = attempts + 1,
                    available_at = CURRENT_TIMESTAMP + INTERVAL '5 minutes'
                WHERE id = ?
                """,
                event.id()
        );
        return event;
    }

    private void deliver(OutboxRow event) {
        JsonNode payload = readPayload(event.payload());
        String title = text(payload, "title", fallbackTitle(event.eventType()));
        String body = text(payload, "body", fallbackBody(event.eventType()));
        UUID relatedApplicationId = uuid(text(payload, "relatedApplicationId", null));
        if (relatedApplicationId == null) {
            relatedApplicationId = uuid(text(payload, "applicationId", null));
        }
        if (relatedApplicationId == null
                && "ACTIVITY_APPLICATION".equals(event.aggregateType())) {
            relatedApplicationId = event.aggregateId();
        }
        jdbcTemplate.update(
                """
                INSERT INTO user_notification (
                    id, recipient_id, event_type, title, body,
                    related_application_id, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """,
                UUID.randomUUID(),
                event.recipientId(),
                event.eventType(),
                title,
                body,
                relatedApplicationId
        );
        jdbcTemplate.update(
                """
                UPDATE notification_outbox
                SET status = 'SENT',
                    sent_at = CURRENT_TIMESTAMP,
                    available_at = CURRENT_TIMESTAMP,
                    last_error = NULL
                WHERE id = ?
                """,
                event.id()
        );
    }

    private void markFailed(OutboxRow event, RuntimeException exception) {
        boolean dead = event.attempt() >= maxAttempts;
        int backoffSeconds = (int) Math.min(
                300,
                15L * Math.max(1, event.attempt())
        );
        jdbcTemplate.update(
                """
                UPDATE notification_outbox
                SET status = ?,
                    available_at = ?,
                    last_error = ?
                WHERE id = ? AND status = 'PROCESSING'
                """,
                dead ? "DEAD" : "FAILED",
                Timestamp.from(Instant.now().plusSeconds(backoffSeconds)),
                truncate(
                        exception.getMessage() == null
                                ? exception.getClass().getSimpleName()
                                : exception.getMessage(),
                        2000
                ),
                event.id()
        );
    }

    private JsonNode readPayload(String payload) {
        try {
            return objectMapper.readTree(payload);
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot read notification payload", exception);
        }
    }

    private String text(JsonNode payload, String field, String fallback) {
        JsonNode value = payload.get(field);
        return value == null || value.isNull() || value.asText().isBlank()
                ? fallback
                : value.asText();
    }

    private UUID uuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private String fallbackTitle(String eventType) {
        return switch (eventType) {
            case "APPLICATION_CONFIRMED" -> "活动已确认";
            case "APPLICATION_NEEDS_CHANGE" -> "活动申请需要补正";
            case "APPLICATION_REJECTED" -> "活动申请已驳回";
            case "APPLICATION_CANCELLED" -> "活动申请已取消";
            case "CHANGE_EFFECTIVE" -> "活动变更已生效";
            case "CHANGE_FAILED" -> "活动变更处理失败";
            case "ACTIVITY_CANCELLED_NO_SHOW" -> "未到场活动已自动取消";
            default -> "活动预约通知";
        };
    }

    private String fallbackBody(String eventType) {
        return switch (eventType) {
            case "ACTIVITY_CANCELLED_NO_SHOW" ->
                    "活动在签到截止后仍未签到，预约已自动取消，所占资源已经释放。";
            default -> "活动预约状态已更新，请进入系统查看。";
        };
    }

    private String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private record OutboxRow(
            UUID id,
            String aggregateType,
            UUID aggregateId,
            String eventType,
            String recipientId,
            String payload,
            int attempt
    ) {
    }
}
