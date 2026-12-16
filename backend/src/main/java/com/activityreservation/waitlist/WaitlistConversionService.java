package com.activityreservation.waitlist;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.audit.AuditService;
import com.activityreservation.auth.AuthRepository;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ResourceType;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WaitlistConversionService {

    private final JdbcTemplate jdbcTemplate;
    private final AuthRepository authRepository;
    private final ActivityWorkflowService workflowService;
    private final AuditService auditService;

    public WaitlistConversionService(
            JdbcTemplate jdbcTemplate,
            AuthRepository authRepository,
            ActivityWorkflowService workflowService,
            AuditService auditService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.authRepository = authRepository;
        this.workflowService = workflowService;
        this.auditService = auditService;
    }

    @Transactional
    public ActivityDtos.ApplicationView createDraft(
            String actorId,
            UUID waitlistId,
            WaitlistDtos.CreateDraftRequest request
    ) {
        CampusUser actor = authRepository.findUser(actorId)
                .orElseThrow(() -> new BusinessException(
                        "USER_NOT_FOUND",
                        "用户不存在",
                        HttpStatus.NOT_FOUND
                ));
        WaitlistState state = jdbcTemplate.query(
                        """
                        SELECT owner_id, starts_at, ends_at, participant_count,
                               status, expires_at
                        FROM waitlist_request
                        WHERE id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> new WaitlistState(
                                resultSet.getString("owner_id"),
                                resultSet.getObject("starts_at", LocalDateTime.class),
                                resultSet.getObject("ends_at", LocalDateTime.class),
                                resultSet.getInt("participant_count"),
                                resultSet.getString("status"),
                                resultSet.getObject("expires_at", OffsetDateTime.class)
                        ),
                        waitlistId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "WAITLIST_NOT_FOUND",
                        "候补申请不存在",
                        HttpStatus.NOT_FOUND
                ));
        if (!actor.id().equals(state.ownerId())
                && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "WAITLIST_ACCESS_DENIED",
                    "不能操作其他账号的候补申请",
                    HttpStatus.FORBIDDEN
            );
        }
        if (!List.of("WAITING", "NOTIFIED").contains(state.status())) {
            throw new BusinessException(
                    "WAITLIST_ALREADY_CLOSED",
                    "该候补申请已经结束",
                    HttpStatus.CONFLICT
            );
        }
        if (state.expiresAt() != null
                && state.expiresAt().isBefore(OffsetDateTime.now())) {
            throw new BusinessException(
                    "WAITLIST_EXPIRED",
                    "该候补申请已经过期",
                    HttpStatus.CONFLICT
            );
        }
        List<ActivityDtos.DemandRequest> demands = jdbcTemplate.query(
                        """
                        SELECT resource_key, quantity
                        FROM waitlist_resource_need
                        WHERE waitlist_request_id = ?
                        ORDER BY resource_key
                        """,
                        (resultSet, rowNumber) -> {
                            String resourceKey = resultSet.getString("resource_key");
                            int splitAt = resourceKey.indexOf(':');
                            return new ActivityDtos.DemandRequest(
                                    ResourceType.valueOf(
                                            resourceKey.substring(0, splitAt)
                                    ),
                                    resourceKey.substring(splitAt + 1),
                                    resultSet.getInt("quantity")
                            );
                        },
                        waitlistId
                );
        ActivityDtos.ApplicationView application = workflowService.create(
                actor.id(),
                new ActivityDtos.CreateRequest(
                        request.title().trim(),
                        request.purpose().trim(),
                        state.participantCount(),
                        state.startsAt(),
                        state.endsAt(),
                        demands
                )
        );
        jdbcTemplate.update(
                """
                UPDATE waitlist_request
                SET status = 'CONVERTED',
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                waitlistId
        );
        int updatedMatch = jdbcTemplate.update(
                """
                UPDATE waitlist_match
                SET status = 'ACCEPTED',
                    resulting_application_id = ?
                WHERE id = (
                    SELECT id
                    FROM waitlist_match
                    WHERE waitlist_request_id = ?
                      AND status IN ('MATCHED', 'NOTIFIED')
                    ORDER BY matched_at DESC
                    LIMIT 1
                )
                """,
                application.id(),
                waitlistId
        );
        if (updatedMatch == 0) {
            jdbcTemplate.update(
                    """
                    INSERT INTO waitlist_match (
                        id, waitlist_request_id, status,
                        matched_at, notified_at, resulting_application_id, notes
                    ) VALUES (
                        ?, ?, 'ACCEPTED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?, ?
                    )
                    """,
                    UUID.randomUUID(),
                    waitlistId,
                    application.id(),
                    "用户根据候补条件创建申请草稿"
            );
        }
        auditService.recordOperation(
                actor.id(),
                "WAITLIST_CONVERTED",
                "WAITLIST_REQUEST",
                waitlistId,
                Map.of("status", state.status()),
                Map.of("status", "CONVERTED"),
                Map.of("applicationId", application.id().toString())
        );
        return application;
    }

    private record WaitlistState(
            String ownerId,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            int participantCount,
            String status,
            OffsetDateTime expiresAt
    ) {
    }
}
