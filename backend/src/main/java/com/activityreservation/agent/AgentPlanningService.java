package com.activityreservation.agent;

import com.activityreservation.audit.AuditService;
import com.activityreservation.auth.AuthRepository;
import com.activityreservation.campus.CampusGateway;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.planning.PlanningDtos;
import com.activityreservation.planning.PlanningService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AgentPlanningService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final int SESSION_SECONDS = 30 * 60;
    private static final int CANDIDATE_SECONDS = 120;
    private static final int HISTORY_LIMIT = 10;

    private final JdbcTemplate jdbcTemplate;
    private final AuthRepository authRepository;
    private final CampusGateway campusGateway;
    private final PlanningService planningService;
    private final ObjectMapper objectMapper;
    private final AuditService auditService;
    private final RemoteAgentModelClient remoteModelClient;
    private final ResourceCatalogService catalogService;
    private final TransactionTemplate transactionTemplate;

    public AgentPlanningService(
            JdbcTemplate jdbcTemplate,
            AuthRepository authRepository,
            CampusGateway campusGateway,
            PlanningService planningService,
            ObjectMapper objectMapper,
            AuditService auditService,
            RemoteAgentModelClient remoteModelClient,
            ResourceCatalogService catalogService,
            TransactionTemplate transactionTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.authRepository = authRepository;
        this.campusGateway = campusGateway;
        this.planningService = planningService;
        this.objectMapper = objectMapper;
        this.auditService = auditService;
        this.remoteModelClient = remoteModelClient;
        this.catalogService = catalogService;
        this.transactionTemplate = transactionTemplate;
    }

    public AgentDtos.PlanResponse plan(
            String actorId,
            UUID requestedSessionId,
            String rawMessage
    ) {
        CampusUser actor = requireOwner(actorId);
        String message = rawMessage.trim();
        SessionRow existingSession = requestedSessionId == null
                ? null
                : loadConversation(actor, requestedSessionId);
        AgentDtos.ExtractedConditions currentConditions = existingSession == null
                ? null
                : readJson(
                        existingSession.conditionsJson(),
                        AgentDtos.ExtractedConditions.class
                );
        List<AgentDtos.ConversationMessage> history = existingSession == null
                ? List.of()
                : loadHistory(requestedSessionId);
        RemoteAgentModelClient.RemoteInterpretation remoteInterpretation =
                remoteModelClient.interpret(message, currentConditions, history);
        AgentDtos.ExtractedConditions conditions = sanitizeConditions(
                remoteInterpretation.conditions()
        );
        String mode = remoteModelClient.modeLabel();
        List<String> questions = clarificationQuestions(conditions);
        boolean complete = questions.isEmpty();
        CandidateComputation computation = complete
                ? computeCandidates(actor, conditions)
                : CandidateComputation.empty();
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(SESSION_SECONDS);
        Instant candidateExpiresAt = now.plusSeconds(CANDIDATE_SECONDS);
        String reply = composeReply(
                remoteInterpretation.reply(),
                complete,
                questions,
                computation
        );
        UUID sessionId = existingSession == null
                ? UUID.randomUUID()
                : requestedSessionId;
        return transactionTemplate.execute(status -> persistPlan(
                actor,
                existingSession,
                sessionId,
                message,
                conditions,
                mode,
                reply,
                questions,
                complete,
                computation,
                expiresAt,
                candidateExpiresAt
        ));
    }

    private SessionRow loadConversation(CampusUser actor, UUID sessionId) {
        SessionRow session = jdbcTemplate.query(
                        """
                        SELECT owner_id, status, extracted_conditions::text,
                               expires_at
                        FROM agent_planning_session
                        WHERE id = ?
                        """,
                        (resultSet, rowNumber) -> new SessionRow(
                                resultSet.getString("owner_id"),
                                resultSet.getString("status"),
                                resultSet.getString("extracted_conditions"),
                                resultSet.getObject(
                                        "expires_at",
                                        java.time.OffsetDateTime.class
                                ).toInstant()
                        ),
                        sessionId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "AGENT_SESSION_NOT_FOUND",
                        "规划对话不存在",
                        HttpStatus.NOT_FOUND
                ));
        if (!actor.id().equals(session.ownerId())
                && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "AGENT_SESSION_ACCESS_DENIED",
                    "不能继续其他账号的规划对话",
                    HttpStatus.FORBIDDEN
            );
        }
        if ("EXPIRED".equals(session.status())
                || session.expiresAt().isBefore(Instant.now())) {
            jdbcTemplate.update(
                    "UPDATE agent_planning_session SET status = 'EXPIRED' WHERE id = ?",
                    sessionId
            );
            throw new BusinessException(
                    "AGENT_SESSION_EXPIRED",
                    "规划对话已过期，请开始新的对话",
                    HttpStatus.CONFLICT
            );
        }
        return session;
    }

    private List<AgentDtos.ConversationMessage> loadHistory(UUID sessionId) {
        List<AgentDtos.ConversationMessage> history = new ArrayList<>(
                jdbcTemplate.query(
                        """
                        SELECT role, content
                        FROM agent_conversation_message
                        WHERE session_id = ?
                        ORDER BY turn_number DESC,
                                 CASE role WHEN 'ASSISTANT' THEN 1 ELSE 0 END DESC
                        LIMIT ?
                        """,
                        (resultSet, rowNumber) -> new AgentDtos.ConversationMessage(
                                resultSet.getString("role"),
                                resultSet.getString("content")
                        ),
                        sessionId,
                        HISTORY_LIMIT
                )
        );
        Collections.reverse(history);
        return history;
    }

    private CandidateComputation computeCandidates(
            CampusUser actor,
            AgentDtos.ExtractedConditions conditions
    ) {
        try {
            PlanningDtos.CandidateResponse response = planningService.candidates(
                    actor.id(),
                    new PlanningDtos.CandidateRequest(
                            conditions.date(),
                            conditions.startsAt(),
                            conditions.endsAt(),
                            conditions.participants(),
                            conditions.equipment(),
                            conditions.preferredVenueCode()
                    )
            );
            List<CandidateSnapshot> snapshots = new ArrayList<>();
            for (PlanningDtos.Candidate candidate : response.candidates()) {
                UUID snapshotId = UUID.randomUUID();
                snapshots.add(new CandidateSnapshot(
                        snapshotId,
                        candidate,
                        candidateView(snapshotId, candidate)
                ));
            }
            return new CandidateComputation(snapshots, null);
        } catch (BusinessException exception) {
            return new CandidateComputation(List.of(), exception.getMessage());
        }
    }

    private String composeReply(
            String modelReply,
            boolean complete,
            List<String> questions,
            CandidateComputation computation
    ) {
        String reply = modelReply == null ? "" : modelReply.trim();
        if (!reply.isBlank()) {
            return reply.length() <= 600 ? reply : reply.substring(0, 600);
        }
        if (!complete) {
            return String.join("", questions);
        }
        if (computation.notice() != null
                && !computation.notice().isBlank()) {
            return computation.notice() + "。";
        }
        if (!computation.snapshots().isEmpty()) {
            return "已更新当前规划，找到 "
                    + computation.snapshots().size()
                    + " 个可组合方案。";
        }
        return "当前条件下没有可用方案，可以继续调整日期、时间、人数或设备。";
    }

    private AgentDtos.PlanResponse persistPlan(
            CampusUser actor,
            SessionRow existingSession,
            UUID sessionId,
            String message,
            AgentDtos.ExtractedConditions conditions,
            String mode,
            String reply,
            List<String> questions,
            boolean complete,
            CandidateComputation computation,
            Instant expiresAt,
            Instant candidateExpiresAt
    ) {
        String conditionsJson = json(conditions);
        int turnNumber;
        if (existingSession == null) {
            turnNumber = 1;
            jdbcTemplate.update(
                    """
                    INSERT INTO agent_planning_session (
                        id, owner_id, status, raw_request,
                        extracted_conditions, created_at, updated_at, expires_at
                    ) VALUES (?, ?, 'ACTIVE', ?, CAST(? AS jsonb),
                              CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?)
                    """,
                    sessionId,
                    actor.id(),
                    message,
                    conditionsJson,
                    java.sql.Timestamp.from(expiresAt)
            );
        } else {
            int updated = jdbcTemplate.update(
                    """
                    UPDATE agent_planning_session
                    SET status = 'ACTIVE',
                        raw_request = ?,
                        extracted_conditions = CAST(? AS jsonb),
                        updated_at = CURRENT_TIMESTAMP,
                        expires_at = ?
                    WHERE id = ?
                      AND owner_id = ?
                      AND status <> 'EXPIRED'
                      AND expires_at > CURRENT_TIMESTAMP
                    """,
                    message,
                    conditionsJson,
                    java.sql.Timestamp.from(expiresAt),
                    sessionId,
                    existingSession.ownerId()
            );
            if (updated == 0) {
                throw new BusinessException(
                        "AGENT_SESSION_EXPIRED",
                        "规划对话已过期，请开始新的对话",
                        HttpStatus.CONFLICT
                );
            }
            Integer nextTurn = jdbcTemplate.queryForObject(
                    """
                    SELECT COALESCE(MAX(turn_number), 0) + 1
                    FROM agent_conversation_message
                    WHERE session_id = ?
                    """,
                    Integer.class,
                    sessionId
            );
            turnNumber = nextTurn == null ? 1 : nextTurn;
        }
        jdbcTemplate.update(
                "DELETE FROM agent_candidate_snapshot WHERE session_id = ?",
                sessionId
        );
        int rank = 1;
        for (CandidateSnapshot snapshot : computation.snapshots()) {
            jdbcTemplate.update(
                    """
                    INSERT INTO agent_candidate_snapshot (
                        id, session_id, venue_resource_key, equipment_plan,
                        explanation, eligible, rank_order,
                        snapshot_at, expires_at, selected
                    ) VALUES (
                        ?, ?, ?, CAST(? AS jsonb), ?, ?, ?,
                        CURRENT_TIMESTAMP, ?, FALSE
                    )
                    """,
                    snapshot.id(),
                    sessionId,
                    snapshot.candidate().venueKey(),
                    json(snapshot.candidate()),
                    snapshot.candidate().explanation(),
                    snapshot.candidate().equipmentFeasible(),
                    rank,
                    java.sql.Timestamp.from(candidateExpiresAt)
            );
            rank++;
        }
        jdbcTemplate.update(
                """
                INSERT INTO agent_conversation_message (
                    id, session_id, role, content, turn_number
                ) VALUES (?, ?, 'USER', ?, ?)
                """,
                UUID.randomUUID(),
                sessionId,
                message,
                turnNumber
        );
        jdbcTemplate.update(
                """
                INSERT INTO agent_conversation_message (
                    id, session_id, role, content, turn_number
                ) VALUES (?, ?, 'ASSISTANT', ?, ?)
                """,
                UUID.randomUUID(),
                sessionId,
                reply,
                turnNumber
        );
        List<AgentDtos.CandidateView> candidates = computation.snapshots().stream()
                .map(CandidateSnapshot::view)
                .toList();
        auditService.recordOperation(
                actor.id(),
                existingSession == null
                        ? "AGENT_PLAN_CREATED"
                        : "AGENT_PLAN_UPDATED",
                "AGENT_PLANNING_SESSION",
                sessionId,
                null,
                Map.of(
                        "complete", complete,
                        "candidateCount", candidates.size(),
                        "turnNumber", turnNumber
                ),
                Map.of("mode", mode)
        );
        return new AgentDtos.PlanResponse(
                sessionId,
                mode,
                complete,
                reply,
                computation.notice(),
                questions,
                conditions,
                candidates,
                List.of(
                        "extractConditions",
                        "listResources",
                        "getAvailability",
                        "validateCandidatePlans"
                ),
                expiresAt,
                candidateExpiresAt
        );
    }

    @Transactional
    public AgentDtos.SelectionResponse select(
            String actorId,
            UUID sessionId,
            UUID snapshotId
    ) {
        CampusUser actor = requireOwner(actorId);
        SessionRow session = jdbcTemplate.query(
                        """
                        SELECT owner_id, status, extracted_conditions::text,
                               expires_at
                        FROM agent_planning_session
                        WHERE id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> new SessionRow(
                                resultSet.getString("owner_id"),
                                resultSet.getString("status"),
                                resultSet.getString("extracted_conditions"),
                                resultSet.getObject("expires_at", java.time.OffsetDateTime.class)
                                        .toInstant()
                        ),
                        sessionId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "AGENT_SESSION_NOT_FOUND",
                        "规划会话不存在",
                        HttpStatus.NOT_FOUND
                ));
        if (!actor.id().equals(session.ownerId())
                && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "AGENT_SESSION_ACCESS_DENIED",
                    "不能选择其他账号的规划候选",
                    HttpStatus.FORBIDDEN
            );
        }
        if (session.expiresAt().isBefore(Instant.now())) {
            jdbcTemplate.update(
                    "UPDATE agent_planning_session SET status = 'EXPIRED' WHERE id = ?",
                    sessionId
            );
            throw new BusinessException(
                    "AGENT_SESSION_EXPIRED",
                    "规划对话已过期，请重新开始",
                    HttpStatus.CONFLICT
            );
        }
        if (!"ACTIVE".equals(session.status())) {
            throw new BusinessException(
                    "AGENT_SESSION_INVALID",
                    "当前规划会话不能继续选择",
                    HttpStatus.CONFLICT
            );
        }
        SnapshotRow snapshot = jdbcTemplate.query(
                        """
                        SELECT equipment_plan::text AS candidate_json,
                               eligible,
                               expires_at
                        FROM agent_candidate_snapshot
                        WHERE id = ?
                          AND session_id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> new SnapshotRow(
                                resultSet.getString("candidate_json"),
                                resultSet.getBoolean("eligible"),
                                resultSet.getObject(
                                        "expires_at",
                                        java.time.OffsetDateTime.class
                                ).toInstant()
                        ),
                        snapshotId,
                        sessionId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "AGENT_CANDIDATE_NOT_FOUND",
                        "候选方案不存在",
                        HttpStatus.NOT_FOUND
                ));
        if (snapshot.expiresAt().isBefore(Instant.now())) {
            throw new BusinessException(
                    "AGENT_CANDIDATE_EXPIRED",
                    "候选方案已过期，请继续发送消息重新规划",
                    HttpStatus.CONFLICT
            );
        }
        if (!snapshot.eligible()) {
            throw new BusinessException(
                    "AGENT_CANDIDATE_INELIGIBLE",
                    "该候选方案设备库存不足，不能采用",
                    HttpStatus.CONFLICT
            );
        }
        var conditions = readJson(session.conditionsJson(), AgentDtos.ExtractedConditions.class);
        var original = readJson(snapshot.candidateJson(), PlanningDtos.Candidate.class);
        var candidate = computeCandidates(actor, conditions).snapshots().stream()
                .map(CandidateSnapshot::candidate)
                .filter(item -> item.venueKey().equals(original.venueKey()) && item.equipmentFeasible())
                .findFirst().orElseThrow(() -> new BusinessException("AGENT_PLAN_CHANGED",
                        "场地或设备可用性已变化，请重新规划", HttpStatus.CONFLICT));
        jdbcTemplate.update(
                """
                UPDATE agent_candidate_snapshot
                SET selected = (id = ?)
                WHERE session_id = ?
                """,
                snapshotId,
                sessionId
        );
        jdbcTemplate.update(
                """
                UPDATE agent_planning_session
                SET status = 'CONVERTED',
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                sessionId
        );
        auditService.recordOperation(
                actor.id(),
                "AGENT_CANDIDATE_SELECTED",
                "AGENT_PLANNING_SESSION",
                sessionId,
                Map.of("status", "ACTIVE"),
                Map.of("status", "CONVERTED"),
                Map.of("snapshotId", snapshotId.toString())
        );
        return new AgentDtos.SelectionResponse(
                remoteModelClient.modeLabel(),
                conditions,
                candidateView(snapshotId, candidate),
                "候选方案已采用，请进入普通申请表单确认并提交审批。"
        );
    }

    private AgentDtos.ExtractedConditions sanitizeConditions(
            AgentDtos.ExtractedConditions conditions
    ) {
        if (conditions == null) {
            return new AgentDtos.ExtractedConditions(
                    null,
                    null,
                    null,
                    null,
                    null,
                    List.of()
            );
        }
        java.util.Set<String> activeResources = catalogService.activeResourceKeys();
        String requestedVenueCode = conditions.preferredVenueCode();
        String venueCode = requestedVenueCode != null
                && (campusGateway.venues().stream()
                        .noneMatch(item -> item.code().equals(requestedVenueCode))
                        || !activeResources.contains("VENUE:" + requestedVenueCode))
                ? null
                : requestedVenueCode;
        List<String> allowedEquipment = campusGateway.equipment().stream()
                .map(item -> item.code())
                .toList();
        Map<String, Integer> equipment = new LinkedHashMap<>();
        if (conditions.equipment() != null) {
            for (PlanningDtos.EquipmentRequirement item : conditions.equipment()) {
                if (item.code() != null
                        && item.quantity() > 0
                        && allowedEquipment.contains(item.code())
                        && activeResources.contains("EQUIPMENT:" + item.code())) {
                    equipment.put(item.code(), item.quantity());
                }
            }
        }
        return new AgentDtos.ExtractedConditions(
                conditions.date(),
                conditions.startsAt(),
                conditions.endsAt(),
                conditions.participants(),
                venueCode,
                equipment.entrySet().stream()
                        .map(entry -> new PlanningDtos.EquipmentRequirement(
                                entry.getKey(),
                                entry.getValue()
                        ))
                        .toList()
        );
    }

    private List<String> clarificationQuestions(
            AgentDtos.ExtractedConditions conditions
    ) {
        List<String> questions = new ArrayList<>();
        if (conditions.date() == null) {
            questions.add("请补充活动日期，例如“2026-12-20”或“明天”。");
        }
        if (conditions.startsAt() == null
                || conditions.endsAt() == null
                || !conditions.endsAt().isAfter(conditions.startsAt())) {
            questions.add("请补充活动开始和结束时间，例如“10点到12点”。");
        }
        if (conditions.participants() == null || conditions.participants() <= 0) {
            questions.add("请补充预计参与人数，例如“40人”。");
        }
        if (conditions.date() != null
                && !conditions.date().isAfter(LocalDate.now(ZONE))) {
            questions.add("活动日期必须晚于今天。");
        }
        return questions;
    }

    private AgentDtos.CandidateView candidateView(
            UUID snapshotId,
            PlanningDtos.Candidate candidate
    ) {
        return new AgentDtos.CandidateView(
                snapshotId,
                candidate.venueKey(),
                candidate.venueCode(),
                candidate.venueName(),
                candidate.capacity(),
                candidate.doorAccess(),
                candidate.equipmentFeasible(),
                candidate.equipment(),
                candidate.explanation(),
                candidate.equipmentFeasible()
        );
    }

    private CampusUser requireOwner(String actorId) {
        CampusUser actor = authRepository.findUser(actorId)
                .orElseThrow(() -> new BusinessException(
                        "USER_NOT_FOUND",
                        "用户不存在",
                        HttpStatus.NOT_FOUND
                ));
        if (!actor.hasRole(ActorRole.ACTIVITY_OWNER)
                && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "ROLE_NOT_ALLOWED",
                    "当前账号不能使用智能规划",
                    HttpStatus.FORBIDDEN
            );
        }
        return actor;
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot serialize agent planning data", exception);
        }
    }

    private <T> T readJson(String value, Class<T> type) {
        try {
            return objectMapper.readValue(value, type);
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot read agent planning data", exception);
        }
    }

    private record SessionRow(
            String ownerId,
            String status,
            String conditionsJson,
            Instant expiresAt
    ) {
    }

    private record SnapshotRow(
            String candidateJson,
            boolean eligible,
            Instant expiresAt
    ) {
    }

    private record CandidateSnapshot(
            UUID id,
            PlanningDtos.Candidate candidate,
            AgentDtos.CandidateView view
    ) {
    }

    private record CandidateComputation(
            List<CandidateSnapshot> snapshots,
            String notice
    ) {

        private static CandidateComputation empty() {
            return new CandidateComputation(List.of(), null);
        }
    }
}
