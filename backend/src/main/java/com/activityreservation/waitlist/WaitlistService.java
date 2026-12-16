package com.activityreservation.waitlist;

import com.activityreservation.activity.ActivityApplicationEntity;
import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ResourceDemandEntity;
import com.activityreservation.audit.AuditService;
import com.activityreservation.auth.AuthRepository;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.commitment.AvailabilityService;
import com.activityreservation.commitment.ResourceAllocationEntity;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ResourceType;
import com.activityreservation.notification.NotificationOutboxService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class WaitlistService {

    private final JdbcTemplate jdbcTemplate;
    private final AuthRepository authRepository;
    private final ResourceCatalogService catalogService;
    private final AvailabilityService availabilityService;
    private final NotificationOutboxService notificationOutboxService;
    private final AuditService auditService;
    private final BookingRuleService bookingRuleService;

    public WaitlistService(
            JdbcTemplate jdbcTemplate,
            AuthRepository authRepository,
            ResourceCatalogService catalogService,
            AvailabilityService availabilityService,
            NotificationOutboxService notificationOutboxService,
            AuditService auditService,
            BookingRuleService bookingRuleService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.authRepository = authRepository;
        this.catalogService = catalogService;
        this.availabilityService = availabilityService;
        this.notificationOutboxService = notificationOutboxService;
        this.auditService = auditService;
        this.bookingRuleService = bookingRuleService;
    }

    @Transactional
    public WaitlistDtos.WaitlistView create(
            String actorId,
            WaitlistDtos.CreateWaitlistRequest request
    ) {
        CampusUser actor = requireOwnerRole(actorId);
        if (!request.endsAt().isAfter(request.startsAt())) {
            throw badRequest("结束时间必须晚于开始时间");
        }
        validateDemands(request.demands());
        validateBookingWindow(request.startsAt(), request.demands());
        ActivityApplicationEntity candidate = candidateApplication(
                actor.id(),
                request.startsAt(),
                request.endsAt(),
                request.participantCount(),
                request.demands()
        );
        if (availabilityService.conflicts(candidate).isEmpty()) {
            throw new BusinessException(
                    "WAITLIST_NOT_REQUIRED",
                    "所选资源当前可用，请直接创建活动申请",
                    HttpStatus.CONFLICT
            );
        }
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO waitlist_request (
                    id, owner_id, starts_at, ends_at,
                    participant_count, status, expires_at
                ) VALUES (?, ?, ?, ?, ?, 'WAITING', ?)
                """,
                id,
                actor.id(),
                request.startsAt(),
                request.endsAt(),
                request.participantCount(),
                request.startsAt()
        );
        for (ActivityDtos.DemandRequest demand : request.demands()) {
            String resourceKey = demand.resourceType().name() + ":"
                    + demand.resourceCode().trim();
            jdbcTemplate.update(
                    """
                    INSERT INTO waitlist_resource_need (
                        id, waitlist_request_id, resource_key, quantity
                    ) VALUES (?, ?, ?, ?)
                    """,
                    UUID.randomUUID(),
                    id,
                    resourceKey,
                    demand.quantity()
            );
        }
        auditService.recordOperation(
                actor.id(),
                "WAITLIST_CREATED",
                "WAITLIST_REQUEST",
                id,
                null,
                Map.of("status", WaitlistStatus.WAITING.name()),
                Map.of(
                        "startsAt", request.startsAt().toString(),
                        "endsAt", request.endsAt().toString()
                )
        );
        return loadView(id);
    }

    @Transactional(readOnly = true)
    public List<WaitlistDtos.WaitlistView> mine(String actorId) {
        CampusUser actor = requireOwnerRole(actorId);
        return jdbcTemplate.queryForList(
                        """
                        SELECT id
                        FROM waitlist_request
                        WHERE owner_id = ?
                        ORDER BY created_at DESC
                        """,
                        UUID.class,
                        actor.id()
                )
                .stream()
                .map(this::loadView)
                .toList();
    }

    @Transactional
    public WaitlistDtos.WaitlistView cancel(String actorId, UUID waitlistId) {
        CampusUser actor = requireOwnerRole(actorId);
        WaitlistRow row = lockRequest(waitlistId);
        requireOwner(actor, row.ownerId());
        if (row.status() == WaitlistStatus.CANCELLED
                || row.status() == WaitlistStatus.CONVERTED
                || row.status() == WaitlistStatus.EXPIRED) {
            throw new BusinessException(
                    "WAITLIST_ALREADY_CLOSED",
                    "候补申请已经结束",
                    HttpStatus.CONFLICT
            );
        }
        jdbcTemplate.update(
                """
                UPDATE waitlist_request
                SET status = 'CANCELLED',
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                waitlistId
        );
        jdbcTemplate.update(
                """
                UPDATE waitlist_match
                SET status = 'DECLINED'
                WHERE waitlist_request_id = ?
                  AND status IN ('MATCHED', 'NOTIFIED')
                """,
                waitlistId
        );
        auditService.recordOperation(
                actor.id(),
                "WAITLIST_CANCELLED",
                "WAITLIST_REQUEST",
                waitlistId,
                Map.of("status", row.status().name()),
                Map.of("status", WaitlistStatus.CANCELLED.name()),
                null
        );
        return loadView(waitlistId);
    }

    @Transactional
    public int matchReleasedAllocations(List<ResourceAllocationEntity> allocations) {
        if (allocations == null || allocations.isEmpty()) {
            return 0;
        }
        List<UUID> waitingIds = jdbcTemplate.queryForList(
                """
                SELECT id
                FROM waitlist_request
                WHERE status = 'WAITING'
                  AND expires_at > CURRENT_TIMESTAMP
                ORDER BY created_at
                FOR UPDATE SKIP LOCKED
                """,
                UUID.class
        );
        int notified = 0;
        for (UUID waitingId : waitingIds) {
            WaitlistRow waiting = loadRow(waitingId);
            List<NeedRow> needs = needs(waitingId);
            boolean relevant = allocations.stream().anyMatch(allocation ->
                    needs.stream().anyMatch(need ->
                            need.resourceKey().equals(allocation.getResourceKey())
                    )
                            && allocation.getStartsAt().isBefore(waiting.endsAt())
                            && allocation.getEndsAt().isAfter(waiting.startsAt())
            );
            if (!relevant) {
                continue;
            }
            ActivityApplicationEntity candidate = candidateFromNeeds(waiting, needs);
            if (!availabilityService.conflicts(candidate).isEmpty()) {
                continue;
            }
            Instant matchExpiresAt = Instant.now().plusSeconds(30 * 60);
            UUID matchId = UUID.randomUUID();
            jdbcTemplate.update(
                    """
                    UPDATE waitlist_request
                    SET status = 'NOTIFIED',
                        updated_at = CURRENT_TIMESTAMP
                    WHERE id = ?
                    """,
                    waitingId
            );
            jdbcTemplate.update(
                    """
                    INSERT INTO waitlist_match (
                        id, waitlist_request_id, status,
                        matched_at, notified_at, expires_at, notes
                    ) VALUES (?, ?, 'NOTIFIED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ?, ?)
                    """,
                    matchId,
                    waitingId,
                    OffsetDateTime.ofInstant(
                            matchExpiresAt,
                            java.time.ZoneOffset.UTC
                    ),
                    "候补资源已释放并经可用性复核"
            );
            notificationOutboxService.publish(
                    "WAITLIST_REQUEST",
                    waitingId,
                    "WAITLIST_MATCHED",
                    waiting.ownerId(),
                    "候补资源可能可用",
                    "您候补的活动时段已有资源释放，可在 30 分钟内重新创建申请草稿。",
                    null
            );
            auditService.recordOperation(
                    "system:waitlist",
                    "WAITLIST_MATCHED",
                    "WAITLIST_REQUEST",
                    waitingId,
                    Map.of("status", WaitlistStatus.WAITING.name()),
                    Map.of("status", WaitlistStatus.NOTIFIED.name()),
                    Map.of("matchId", matchId.toString())
            );
            notified++;
        }
        return notified;
    }

    @Transactional
    public int expireOverdueWaitlists() {
        int expiredMatches = jdbcTemplate.update(
                """
                UPDATE waitlist_match
                SET status = 'EXPIRED'
                WHERE status = 'NOTIFIED'
                  AND expires_at <= CURRENT_TIMESTAMP
                """
        );
        jdbcTemplate.update(
                """
                UPDATE waitlist_request r
                SET status = 'WAITING',
                    updated_at = CURRENT_TIMESTAMP
                WHERE r.status = 'NOTIFIED'
                  AND r.expires_at > CURRENT_TIMESTAMP
                  AND NOT EXISTS (
                      SELECT 1 FROM waitlist_match m
                      WHERE m.waitlist_request_id = r.id
                        AND m.status = 'NOTIFIED'
                  )
                """
        );
        int expiredRequests = jdbcTemplate.update(
                """
                UPDATE waitlist_request
                SET status = 'EXPIRED',
                    updated_at = CURRENT_TIMESTAMP
                WHERE status IN ('WAITING', 'NOTIFIED')
                  AND expires_at <= CURRENT_TIMESTAMP
                """
        );
        return expiredMatches + expiredRequests;
    }

    private void validateDemands(List<ActivityDtos.DemandRequest> demands) {
        LinkedHashMap<String, ActivityDtos.DemandRequest> unique = new LinkedHashMap<>();
        int venueCount = 0;
        for (ActivityDtos.DemandRequest demand : demands) {
            String code = demand.resourceCode().trim();
            String key = demand.resourceType().name() + ":" + code;
            if (unique.putIfAbsent(key, demand) != null) {
                throw badRequest("候补资源不能重复");
            }
            if (!catalogService.isActive(key)) {
                throw badRequest("候补不能包含已停用资源");
            }
            if (demand.resourceType() == ResourceType.VENUE) {
                venueCount++;
            }
        }
        if (venueCount != 1) {
            throw badRequest("候补申请必须且只能选择一个场地");
        }
    }

    private void validateBookingWindow(
            LocalDateTime startsAt,
            List<ActivityDtos.DemandRequest> demands
    ) {
        LocalDateTime earliest = null;
        LocalDateTime latest = null;
        LocalDateTime now = LocalDateTime.now();
        for (ActivityDtos.DemandRequest demand : demands) {
            String key = demand.resourceType().name() + ":" + demand.resourceCode().trim();
            var rule = bookingRuleService.currentForResource(key);
            LocalDateTime resourceEarliest = now.plusMinutes(
                    rule.minimumNoticeMinutes()
            );
            LocalDateTime resourceLatest = now.plusDays(
                    rule.maximumAdvanceDays()
            );
            earliest = earliest == null || resourceEarliest.isAfter(earliest)
                    ? resourceEarliest
                    : earliest;
            latest = latest == null || resourceLatest.isBefore(latest)
                    ? resourceLatest
                    : latest;
        }
        if (earliest != null && startsAt.isBefore(earliest)) {
            throw badRequest("活动开始时间距离当前时间过近");
        }
        if (latest != null && startsAt.isAfter(latest)) {
            throw badRequest("活动开始时间超过允许的最远预约日期");
        }
    }

    private ActivityApplicationEntity candidateApplication(
            String ownerId,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            int participantCount,
            List<ActivityDtos.DemandRequest> demands
    ) {
        ActivityApplicationEntity candidate = new ActivityApplicationEntity(
                ownerId,
                "waitlist-check",
                "waitlist-check",
                participantCount,
                startsAt,
                endsAt
        );
        demands.forEach(demand -> candidate.addDemand(new ResourceDemandEntity(
                demand.resourceType(),
                demand.resourceCode().trim(),
                demand.quantity(),
                startsAt,
                endsAt
        )));
        return candidate;
    }

    private ActivityApplicationEntity candidateFromNeeds(
            WaitlistRow waiting,
            List<NeedRow> needs
    ) {
        List<ActivityDtos.DemandRequest> demands = needs.stream()
                .map(need -> new ActivityDtos.DemandRequest(
                        ResourceType.valueOf(
                                need.resourceKey().substring(
                                        0,
                                        need.resourceKey().indexOf(':')
                                )
                        ),
                        need.resourceKey().substring(
                                need.resourceKey().indexOf(':') + 1
                        ),
                        need.quantity()
                ))
                .toList();
        return candidateApplication(
                waiting.ownerId(),
                waiting.startsAt(),
                waiting.endsAt(),
                waiting.participantCount(),
                demands
        );
    }

    private WaitlistDtos.WaitlistView loadView(UUID waitlistId) {
        WaitlistRow row = loadRow(waitlistId);
        List<WaitlistDtos.ResourceNeedView> resources = jdbcTemplate.query(
                """
                SELECT n.resource_key, n.quantity, rc.name
                FROM waitlist_resource_need n
                LEFT JOIN resource_catalog rc ON rc.resource_key = n.resource_key
                WHERE n.waitlist_request_id = ?
                ORDER BY n.resource_key
                """,
                (resultSet, rowNumber) -> new WaitlistDtos.ResourceNeedView(
                        resultSet.getString("resource_key"),
                        resultSet.getString("name") == null
                                ? resultSet.getString("resource_key")
                                : resultSet.getString("name"),
                        resultSet.getInt("quantity")
                ),
                waitlistId
        );
        MatchRow match = latestMatch(waitlistId);
        return new WaitlistDtos.WaitlistView(
                row.id(),
                row.startsAt(),
                row.endsAt(),
                row.participantCount(),
                row.status(),
                row.createdAt(),
                row.updatedAt(),
                row.expiresAt(),
                match == null ? null : match.id(),
                match == null ? null : match.status(),
                match == null ? null : match.expiresAt(),
                resources
        );
    }

    private WaitlistRow loadRow(UUID id) {
        return jdbcTemplate.query(
                        """
                        SELECT id, owner_id, starts_at, ends_at,
                               participant_count, status,
                               created_at, updated_at, expires_at
                        FROM waitlist_request
                        WHERE id = ?
                        """,
                        (resultSet, rowNumber) -> waitlistRow(resultSet),
                        id
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "WAITLIST_NOT_FOUND",
                        "候补申请不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private WaitlistRow lockRequest(UUID id) {
        return jdbcTemplate.query(
                        """
                        SELECT id, owner_id, starts_at, ends_at,
                               participant_count, status,
                               created_at, updated_at, expires_at
                        FROM waitlist_request
                        WHERE id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> waitlistRow(resultSet),
                        id
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "WAITLIST_NOT_FOUND",
                        "候补申请不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private WaitlistRow waitlistRow(ResultSet resultSet) throws SQLException {
        return new WaitlistRow(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("owner_id"),
                resultSet.getObject("starts_at", LocalDateTime.class),
                resultSet.getObject("ends_at", LocalDateTime.class),
                resultSet.getInt("participant_count"),
                WaitlistStatus.valueOf(resultSet.getString("status")),
                toInstant(resultSet, "created_at"),
                toInstant(resultSet, "updated_at"),
                toInstant(resultSet, "expires_at")
        );
    }

    private List<NeedRow> needs(UUID waitlistId) {
        return jdbcTemplate.query(
                """
                SELECT resource_key, quantity
                FROM waitlist_resource_need
                WHERE waitlist_request_id = ?
                ORDER BY resource_key
                """,
                (resultSet, rowNumber) -> new NeedRow(
                        resultSet.getString("resource_key"),
                        resultSet.getInt("quantity")
                ),
                waitlistId
        );
    }

    private MatchRow latestMatch(UUID waitlistId) {
        return jdbcTemplate.query(
                        """
                        SELECT id, status, expires_at
                        FROM waitlist_match
                        WHERE waitlist_request_id = ?
                        ORDER BY matched_at DESC
                        LIMIT 1
                        """,
                        (resultSet, rowNumber) -> new MatchRow(
                                resultSet.getObject("id", UUID.class),
                                resultSet.getString("status"),
                                toInstant(resultSet, "expires_at")
                        ),
                        waitlistId
                )
                .stream()
                .findFirst()
                .orElse(null);
    }

    private CampusUser requireOwnerRole(String actorId) {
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
                    "当前账号不能使用候补预约",
                    HttpStatus.FORBIDDEN
            );
        }
        return actor;
    }

    private void requireOwner(CampusUser actor, String ownerId) {
        if (!actor.id().equals(ownerId)
                && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "WAITLIST_ACCESS_DENIED",
                    "不能操作其他账号的候补申请",
                    HttpStatus.FORBIDDEN
            );
        }
    }

    private Instant toInstant(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private BusinessException badRequest(String message) {
        return new BusinessException(
                "INVALID_WAITLIST",
                message,
                HttpStatus.BAD_REQUEST
        );
    }

    private record WaitlistRow(
            UUID id,
            String ownerId,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            int participantCount,
            WaitlistStatus status,
            Instant createdAt,
            Instant updatedAt,
            Instant expiresAt
    ) {
    }

    private record NeedRow(
            String resourceKey,
            int quantity
    ) {
    }

    private record MatchRow(
            UUID id,
            String status,
            Instant expiresAt
    ) {
    }
}
