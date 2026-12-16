package com.activityreservation.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class NotificationOutboxService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public NotificationOutboxService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public UUID publish(
            UUID applicationId,
            String eventType,
            String recipientId,
            String title,
            String body
    ) {
        return publish(
                "ACTIVITY_APPLICATION",
                applicationId,
                eventType,
                recipientId,
                title,
                body,
                applicationId
        );
    }

    @Transactional
    public UUID publish(
            String aggregateType,
            UUID aggregateId,
            String eventType,
            String recipientId,
            String title,
            String body,
            UUID relatedApplicationId
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("aggregateType", aggregateType);
        if (relatedApplicationId != null) {
            payload.put("applicationId", relatedApplicationId);
            payload.put("relatedApplicationId", relatedApplicationId);
        }
        payload.put("eventType", eventType);
        payload.put("title", title);
        payload.put("body", body);
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Cannot serialize notification payload", exception);
        }
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO notification_outbox (
                    id, aggregate_type, aggregate_id, event_type,
                    recipient_id, payload, status, available_at
                ) VALUES (
                    ?, ?, ?, ?, ?,
                    CAST(? AS jsonb), 'PENDING', CURRENT_TIMESTAMP
                )
                """,
                id,
                aggregateType,
                aggregateId,
                eventType,
                recipientId,
                json
        );
        return id;
    }
}
