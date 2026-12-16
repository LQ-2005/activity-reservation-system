package com.activityreservation.audit;

import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.ApprovalStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AuditService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public AuditService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void recordStatusChange(
            UUID applicationId,
            ApplicationStatus fromStatus,
            ApplicationStatus toStatus,
            String actorId,
            String reason
    ) {
        if (fromStatus == toStatus) {
            return;
        }
        jdbcTemplate.update(
                """
                INSERT INTO activity_status_history (
                    id, application_id, from_status, to_status,
                    actor_id, reason, occurred_at
                ) VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """,
                UUID.randomUUID(),
                applicationId,
                fromStatus == null ? null : fromStatus.name(),
                toStatus.name(),
                actorId,
                reason
        );
    }

    @Transactional
    public void recordApprovalCreated(ApprovalTaskEntity task) {
        insertApprovalHistory(task, 1);
    }

    @Transactional
    public void recordApprovalDecided(ApprovalTaskEntity task) {
        Integer revision = jdbcTemplate.queryForObject(
                """
                SELECT COALESCE(max(revision), 0) + 1
                FROM approval_task_history
                WHERE approval_task_id = ?
                """,
                Integer.class,
                task.getId()
        );
        insertApprovalHistory(task, revision == null ? 2 : revision);
    }

    @Transactional
    public void recordOperation(
            String actorId,
            String action,
            String aggregateType,
            UUID aggregateId,
            Map<String, ?> beforeState,
            Map<String, ?> afterState,
            Map<String, ?> metadata
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO operation_audit (
                    actor_id, action, aggregate_type, aggregate_id,
                    before_state, after_state, metadata, created_at
                ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), CURRENT_TIMESTAMP)
                """,
                actorId,
                action,
                aggregateType,
                aggregateId,
                json(beforeState),
                json(afterState),
                json(metadata)
        );
    }

    @Transactional(readOnly = true)
    public List<AuditDtos.StatusHistoryView> statusHistory(UUID applicationId, int limit) {
        StringBuilder sql = new StringBuilder(
                """
                SELECT h.id, h.application_id, a.title,
                       h.from_status, h.to_status, h.actor_id,
                       COALESCE(p.display_name, h.actor_id) AS actor_name,
                       h.reason, h.occurred_at
                FROM activity_status_history h
                JOIN activity_applications a ON a.id = h.application_id
                LEFT JOIN campus_user_projection p ON p.user_id = h.actor_id
                WHERE 1 = 1
                """
        );
        List<Object> arguments = new java.util.ArrayList<>();
        if (applicationId != null) {
            sql.append(" AND h.application_id = ?");
            arguments.add(applicationId);
        }
        sql.append(" ORDER BY h.occurred_at DESC, h.id DESC LIMIT ?");
        arguments.add(clampLimit(limit));
        return jdbcTemplate.query(
                sql.toString(),
                (resultSet, rowNumber) -> new AuditDtos.StatusHistoryView(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("application_id", UUID.class),
                        resultSet.getString("title"),
                        enumValue(ApplicationStatus.class, resultSet.getString("from_status")),
                        ApplicationStatus.valueOf(resultSet.getString("to_status")),
                        resultSet.getString("actor_id"),
                        resultSet.getString("actor_name"),
                        resultSet.getString("reason"),
                        toInstant(resultSet, "occurred_at")
                ),
                arguments.toArray()
        );
    }

    @Transactional(readOnly = true)
    public List<AuditDtos.ApprovalHistoryView> approvalHistory(UUID applicationId, int limit) {
        String applicationFilterInitial = applicationId == null
                ? ""
                : " AND t.application_id = ?";
        String applicationFilterChange = applicationId == null
                ? ""
                : " AND c.application_id = ?";
        String sql = """
                SELECT *
                FROM (
                    SELECT h.id, h.approval_task_id, t.application_id,
                           a.title, t.resource_key, h.revision, h.status,
                           h.decided_by,
                           COALESCE(p.display_name, h.decided_by) AS decided_by_name,
                           h.reason, h.payload_version, h.decided_at, h.recorded_at,
                           'INITIAL' AS record_type, t.basis
                    FROM approval_task_history h
                    JOIN approval_tasks t ON t.id = h.approval_task_id
                    JOIN activity_applications a ON a.id = t.application_id
                    LEFT JOIN campus_user_projection p ON p.user_id = h.decided_by
                    WHERE 1 = 1 %s

                    UNION ALL

                    SELECT i.id, i.id AS approval_task_id, c.application_id,
                           a.title,
                           COALESCE(i.new_resource_key, i.old_resource_key) AS resource_key,
                           1 AS revision,
                           CASE
                               WHEN i.approval_status = 'PENDING'
                                AND c.status <> 'PENDING' THEN 'CANCELLED'
                               ELSE i.approval_status
                           END AS status,
                           i.decided_by,
                           COALESCE(p.display_name, i.decided_by) AS decided_by_name,
                           i.decision_reason AS reason,
                           0 AS payload_version,
                           i.decided_at,
                           COALESCE(i.decided_at, c.requested_at) AS recorded_at,
                           'CHANGE' AS record_type, CASE WHEN i.item_type='SAFETY' THEN '安全保障复核' ELSE '受影响资源复核' END AS basis
                    FROM change_request_item i
                    JOIN activity_change_request c ON c.id = i.change_request_id
                    JOIN activity_applications a ON a.id = c.application_id
                    LEFT JOIN campus_user_projection p ON p.user_id = i.decided_by
                    WHERE i.item_type IN ('VENUE', 'EQUIPMENT', 'SAFETY') %s
                ) history
                ORDER BY recorded_at DESC, revision DESC
                LIMIT ?
                """.formatted(applicationFilterInitial, applicationFilterChange);
        List<Object> arguments = new java.util.ArrayList<>();
        if (applicationId != null) {
            arguments.add(applicationId);
            arguments.add(applicationId);
        }
        arguments.add(clampLimit(limit));
        return jdbcTemplate.query(
                sql,
                (resultSet, rowNumber) -> new AuditDtos.ApprovalHistoryView(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("approval_task_id", UUID.class),
                        resultSet.getObject("application_id", UUID.class),
                        resultSet.getString("title"),
                        resultSet.getString("resource_key"),
                        resultSet.getInt("revision"),
                        ApprovalStatus.valueOf(resultSet.getString("status")),
                        resultSet.getString("decided_by"),
                        resultSet.getString("decided_by_name"),
                        resultSet.getString("reason"),
                        resultSet.getInt("payload_version"),
                        toInstant(resultSet, "decided_at"),
                        toInstant(resultSet, "recorded_at"),
                        resultSet.getString("record_type"), resultSet.getString("basis")
                ),
                arguments.toArray()
        );
    }

    @Transactional(readOnly = true)
    public List<AuditDtos.OperationAuditView> operationAudit(
            UUID aggregateId,
            String action,
            int limit
    ) {
        StringBuilder sql = new StringBuilder(
                """
                SELECT o.id, o.actor_id,
                       COALESCE(p.display_name, o.actor_id) AS actor_name,
                       o.action, o.aggregate_type, o.aggregate_id,
                       o.before_state::text AS before_state,
                       o.after_state::text AS after_state,
                       o.metadata::text AS metadata,
                       o.created_at
                FROM operation_audit o
                LEFT JOIN campus_user_projection p ON p.user_id = o.actor_id
                WHERE 1 = 1
                """
        );
        List<Object> arguments = new java.util.ArrayList<>();
        if (aggregateId != null) {
            sql.append(" AND o.aggregate_id = ?");
            arguments.add(aggregateId);
        }
        if (action != null && !action.isBlank()) {
            sql.append(" AND o.action = ?");
            arguments.add(action.trim());
        }
        sql.append(" ORDER BY o.created_at DESC, o.id DESC LIMIT ?");
        arguments.add(clampLimit(limit));
        return jdbcTemplate.query(
                sql.toString(),
                (resultSet, rowNumber) -> new AuditDtos.OperationAuditView(
                        resultSet.getLong("id"),
                        resultSet.getString("actor_id"),
                        resultSet.getString("actor_name"),
                        resultSet.getString("action"),
                        resultSet.getString("aggregate_type"),
                        resultSet.getObject("aggregate_id", UUID.class),
                        jsonNode(resultSet.getString("before_state")),
                        jsonNode(resultSet.getString("after_state")),
                        jsonNode(resultSet.getString("metadata")),
                        toInstant(resultSet, "created_at")
                ),
                arguments.toArray()
        );
    }

    private void insertApprovalHistory(ApprovalTaskEntity task, int revision) {
        jdbcTemplate.update(
                """
                INSERT INTO approval_task_history (
                    id, approval_task_id, revision, status,
                    decided_by, reason, payload_version,
                    decided_at, recorded_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """,
                UUID.randomUUID(),
                task.getId(),
                revision,
                task.getStatus().name(),
                task.getDecidedBy(),
                task.getReason(),
                task.getPayloadVersion(),
                task.getDecidedAt() == null
                        ? null
                        : OffsetDateTime.ofInstant(task.getDecidedAt(), java.time.ZoneOffset.UTC)
        );
    }

    private String json(Map<String, ?> value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot serialize audit data", exception);
        }
    }

    private JsonNode jsonNode(String value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.readTree(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot read audit data", exception);
        }
    }

    private int clampLimit(int limit) {
        return Math.max(1, Math.min(limit, 200));
    }

    private <T extends Enum<T>> T enumValue(Class<T> type, String value) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    private Instant toInstant(java.sql.ResultSet resultSet, String column)
            throws java.sql.SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
