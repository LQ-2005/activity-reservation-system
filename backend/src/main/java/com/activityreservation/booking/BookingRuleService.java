package com.activityreservation.booking;

import com.activityreservation.audit.AuditService;
import com.activityreservation.common.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class BookingRuleService {

    private final JdbcTemplate jdbcTemplate;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public BookingRuleService(
            JdbcTemplate jdbcTemplate,
            AuditService auditService,
            ObjectMapper objectMapper
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public BookingRule current() {
        return currentForResource(null);
    }

    @Transactional(readOnly = true)
    public BookingRule currentForResource(String resourceKey) {
        if (resourceKey != null && !resourceKey.isBlank()) {
            BookingRule specific = jdbcTemplate.query(
                            """
                            SELECT *
                            FROM booking_rule
                            WHERE resource_key = ?
                              AND active = TRUE
                            ORDER BY version DESC
                            LIMIT 1
                            """,
                            (resultSet, rowNumber) -> rule(resultSet),
                            resourceKey
                    )
                    .stream()
                    .findFirst()
                    .orElse(null);
            if (specific != null) {
                return specific;
            }
        }
        return jdbcTemplate.query(
                        """
                        SELECT *
                        FROM booking_rule
                        WHERE resource_key IS NULL
                          AND active = TRUE
                        ORDER BY version DESC
                        LIMIT 1
                        """,
                        (resultSet, rowNumber) -> rule(resultSet)
                )
                .stream()
                .findFirst()
                .orElseGet(this::defaultRule);
    }

    @Transactional
    public BookingRule update(
            String actorId,
            int cancelDeadlineMinutes,
            int checkInOpenMinutesBefore,
            int checkInCloseMinutesAfter,
            int equipmentReturnGraceMinutes,
            int setupBufferMinutes,
            int cleanupBufferMinutes,
            int minimumNoticeMinutes,
            int maximumAdvanceDays
    ) {
        return update(
                actorId,
                null,
                cancelDeadlineMinutes,
                checkInOpenMinutesBefore,
                checkInCloseMinutesAfter,
                equipmentReturnGraceMinutes,
                setupBufferMinutes,
                cleanupBufferMinutes,
                minimumNoticeMinutes,
                maximumAdvanceDays
        );
    }

    @Transactional
    public BookingRule update(
            String actorId,
            String resourceKey,
            int cancelDeadlineMinutes,
            int checkInOpenMinutesBefore,
            int checkInCloseMinutesAfter,
            int equipmentReturnGraceMinutes,
            int setupBufferMinutes,
            int cleanupBufferMinutes,
            int minimumNoticeMinutes,
            int maximumAdvanceDays
    ) {
        validate(
                cancelDeadlineMinutes,
                checkInOpenMinutesBefore,
                checkInCloseMinutesAfter,
                equipmentReturnGraceMinutes,
                setupBufferMinutes,
                cleanupBufferMinutes,
                minimumNoticeMinutes,
                maximumAdvanceDays
        );
        String normalizedResourceKey = resourceKey == null || resourceKey.isBlank()
                ? null
                : resourceKey.trim();
        BookingRule before = currentForResource(normalizedResourceKey);
        Integer nextVersion = normalizedResourceKey == null
                ? jdbcTemplate.queryForObject(
                        """
                        SELECT COALESCE(max(version), 0) + 1
                        FROM booking_rule
                        WHERE resource_key IS NULL
                        """,
                        Integer.class
                )
                : jdbcTemplate.queryForObject(
                        """
                        SELECT COALESCE(max(version), 0) + 1
                        FROM booking_rule
                        WHERE resource_key = ?
                        """,
                        Integer.class,
                        normalizedResourceKey
                );
        int version = nextVersion == null ? 1 : nextVersion;
        if (normalizedResourceKey == null) {
            jdbcTemplate.update(
                    """
                    UPDATE booking_rule
                    SET active = FALSE,
                        effective_until = CURRENT_TIMESTAMP
                    WHERE resource_key IS NULL
                      AND active = TRUE
                    """
            );
        } else {
            jdbcTemplate.update(
                    """
                    UPDATE booking_rule
                    SET active = FALSE,
                        effective_until = CURRENT_TIMESTAMP
                    WHERE resource_key = ?
                      AND active = TRUE
                    """,
                    normalizedResourceKey
            );
        }
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO booking_rule (
                    id, resource_key, version,
                    cancel_deadline_minutes, check_in_open_minutes_before,
                    check_in_close_minutes_after, equipment_return_grace_minutes,
                    setup_buffer_minutes, cleanup_buffer_minutes,
                    minimum_notice_minutes, maximum_advance_days,
                    active, effective_from, created_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE, CURRENT_TIMESTAMP, ?)
                """,
                id,
                normalizedResourceKey,
                version,
                cancelDeadlineMinutes,
                checkInOpenMinutesBefore,
                checkInCloseMinutesAfter,
                equipmentReturnGraceMinutes,
                setupBufferMinutes,
                cleanupBufferMinutes,
                minimumNoticeMinutes,
                maximumAdvanceDays,
                actorId
        );
        BookingRule after = currentForResource(normalizedResourceKey);
        auditService.recordOperation(
                actorId,
                "BOOKING_RULE_UPDATED",
                "BOOKING_RULE",
                id,
                state(before),
                state(after),
                Map.of(
                        "previousVersion", before.version(),
                        "newVersion", after.version(),
                        "resourceKey", normalizedResourceKey == null ? "GLOBAL" : normalizedResourceKey
                )
        );
        return after;
    }

    @Transactional
    public void saveSnapshot(UUID applicationId) {
        BookingRule global = current();
        List<String> resourceKeys = jdbcTemplate.queryForList(
                """
                SELECT DISTINCT resource_key
                FROM resource_demands
                WHERE application_id = ?
                ORDER BY resource_key
                """,
                String.class,
                applicationId
        );
        Map<String, Object> snapshotData = new LinkedHashMap<>();
        snapshotData.put("global", state(global));
        Map<String, Object> resourceRules = new LinkedHashMap<>();
        for (String resourceKey : resourceKeys) {
            resourceRules.put(resourceKey, state(currentForResource(resourceKey)));
        }
        snapshotData.put("resources", resourceRules);
        String snapshot;
        try {
            snapshot = objectMapper.writeValueAsString(snapshotData);
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot serialize booking rule snapshot", exception);
        }
        jdbcTemplate.update(
                """
                INSERT INTO booking_rule_snapshot (
                    id, application_id, rule_version, snapshot
                ) VALUES (?, ?, ?, CAST(? AS jsonb))
                ON CONFLICT (application_id) DO UPDATE SET
                    rule_version = EXCLUDED.rule_version,
                    snapshot = EXCLUDED.snapshot,
                    created_at = CURRENT_TIMESTAMP
                """,
                UUID.randomUUID(),
                applicationId,
                global.version(),
                snapshot
        );
    }

    @Transactional(readOnly = true)
    public BookingRule ruleForApplication(UUID applicationId) {
        JsonNode root = snapshotRoot(applicationId);
        if (root == null) {
            return current();
        }
        JsonNode global = root.has("global") ? root.get("global") : root;
        return fromSnapshot(global, current());
    }

    @Transactional(readOnly = true)
    public BookingRule ruleForApplicationResource(
            UUID applicationId,
            String resourceKey
    ) {
        JsonNode root = snapshotRoot(applicationId);
        if (root == null) {
            return currentForResource(resourceKey);
        }
        JsonNode resources = root.get("resources");
        if (resources != null && resources.has(resourceKey)) {
            return fromSnapshot(resources.get(resourceKey), currentForResource(resourceKey));
        }
        JsonNode global = root.has("global") ? root.get("global") : root;
        return fromSnapshot(global, current());
    }

    @Transactional(readOnly = true)
    public long futureConfirmedImpact() {
        return futureConfirmedImpact(null);
    }

    @Transactional(readOnly = true)
    public long futureConfirmedImpact(String resourceKey) {
        Long count;
        if (resourceKey == null || resourceKey.isBlank()) {
            count = jdbcTemplate.queryForObject(
                    """
                    SELECT count(*)
                    FROM activity_applications
                    WHERE status IN ('CONFIRMED', 'IN_PROGRESS')
                      AND starts_at > CURRENT_TIMESTAMP
                    """,
                    Long.class
            );
        } else {
            count = jdbcTemplate.queryForObject(
                    """
                    SELECT count(DISTINCT a.id)
                    FROM activity_applications a
                    JOIN resource_demands d ON d.application_id = a.id
                    WHERE a.status IN ('CONFIRMED', 'IN_PROGRESS')
                      AND a.starts_at > CURRENT_TIMESTAMP
                      AND d.resource_key = ?
                    """,
                    Long.class,
                    resourceKey
            );
        }
        return count == null ? 0 : count;
    }

    private JsonNode snapshotRoot(UUID applicationId) {
        List<String> values = jdbcTemplate.queryForList(
                """
                SELECT snapshot::text
                FROM booking_rule_snapshot
                WHERE application_id = ?
                """,
                String.class,
                applicationId
        );
        if (values.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.readTree(values.get(0));
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot read booking rule snapshot", exception);
        }
    }

    private BookingRule fromSnapshot(JsonNode node, BookingRule fallback) {
        if (node == null || node.isNull()) {
            return fallback;
        }
        return new BookingRule(
                fallback.id(),
                fallback.resourceKey(),
                node.path("version").asInt(fallback.version()),
                node.path("cancelDeadlineMinutes").asInt(fallback.cancelDeadlineMinutes()),
                node.path("checkInOpenMinutesBefore").asInt(fallback.checkInOpenMinutesBefore()),
                node.path("checkInCloseMinutesAfter").asInt(fallback.checkInCloseMinutesAfter()),
                node.path("equipmentReturnGraceMinutes").asInt(fallback.equipmentReturnGraceMinutes()),
                node.path("setupBufferMinutes").asInt(fallback.setupBufferMinutes()),
                node.path("cleanupBufferMinutes").asInt(fallback.cleanupBufferMinutes()),
                node.path("minimumNoticeMinutes").asInt(fallback.minimumNoticeMinutes()),
                node.path("maximumAdvanceDays").asInt(fallback.maximumAdvanceDays()),
                true
        );
    }

    private BookingRule rule(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        return new BookingRule(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("resource_key"),
                resultSet.getInt("version"),
                resultSet.getInt("cancel_deadline_minutes"),
                resultSet.getInt("check_in_open_minutes_before"),
                resultSet.getInt("check_in_close_minutes_after"),
                resultSet.getInt("equipment_return_grace_minutes"),
                resultSet.getInt("setup_buffer_minutes"),
                resultSet.getInt("cleanup_buffer_minutes"),
                resultSet.getInt("minimum_notice_minutes"),
                resultSet.getInt("maximum_advance_days"),
                resultSet.getBoolean("active")
        );
    }

    private BookingRule defaultRule() {
        return new BookingRule(
                null,
                null,
                0,
                120,
                30,
                15,
                30,
                0,
                0,
                0,
                90,
                true
        );
    }

    private Map<String, Object> state(BookingRule rule) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("version", rule.version());
        state.put("cancelDeadlineMinutes", rule.cancelDeadlineMinutes());
        state.put("checkInOpenMinutesBefore", rule.checkInOpenMinutesBefore());
        state.put("checkInCloseMinutesAfter", rule.checkInCloseMinutesAfter());
        state.put("equipmentReturnGraceMinutes", rule.equipmentReturnGraceMinutes());
        state.put("setupBufferMinutes", rule.setupBufferMinutes());
        state.put("cleanupBufferMinutes", rule.cleanupBufferMinutes());
        state.put("minimumNoticeMinutes", rule.minimumNoticeMinutes());
        state.put("maximumAdvanceDays", rule.maximumAdvanceDays());
        return state;
    }

    private void validate(
            int cancelDeadlineMinutes,
            int checkInOpenMinutesBefore,
            int checkInCloseMinutesAfter,
            int equipmentReturnGraceMinutes,
            int setupBufferMinutes,
            int cleanupBufferMinutes,
            int minimumNoticeMinutes,
            int maximumAdvanceDays
    ) {
        if (cancelDeadlineMinutes < 0
                || checkInOpenMinutesBefore < 0
                || checkInCloseMinutesAfter < 0
                || equipmentReturnGraceMinutes < 0
                || setupBufferMinutes < 0
                || cleanupBufferMinutes < 0
                || minimumNoticeMinutes < 0
                || maximumAdvanceDays <= 0) {
            throw new BusinessException(
                    "INVALID_BOOKING_RULE",
                    "预约规则数值不合法",
                    HttpStatus.BAD_REQUEST
            );
        }
    }
}
