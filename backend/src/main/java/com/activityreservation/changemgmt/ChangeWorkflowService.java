package com.activityreservation.changemgmt;

import com.activityreservation.activity.ActivityApplicationEntity;
import com.activityreservation.activity.ActivityApplicationRepository;
import com.activityreservation.activity.ResourceDemandEntity;
import com.activityreservation.audit.AuditService;
import com.activityreservation.auth.AuthRepository;
import com.activityreservation.booking.BookingRule;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.campus.CampusGateway;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.campus.CampusVenue;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.commitment.AvailabilityService;
import com.activityreservation.commitment.ResourceAllocationEntity;
import com.activityreservation.commitment.ResourceCommitmentEntity;
import com.activityreservation.commitment.ResourceCommitmentRepository;
import com.activityreservation.commitment.ResourceLockRepository;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.ApprovalStatus;
import com.activityreservation.domain.ChangeStatus;
import com.activityreservation.domain.CommitmentStatus;
import com.activityreservation.domain.DecisionType;
import com.activityreservation.domain.ResourceType;
import com.activityreservation.notification.NotificationOutboxService;
import com.activityreservation.waitlist.WaitlistService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ChangeWorkflowService {

    private final ActivityApplicationRepository applicationRepository;
    private final AuthRepository authRepository;
    private final CampusGateway campusGateway;
    private final AvailabilityService availabilityService;
    private final ResourceCatalogService catalogService;
    private final ResourceCommitmentRepository commitmentRepository;
    private final ResourceLockRepository lockRepository;
    private final JdbcTemplate jdbcTemplate;
    private final NotificationOutboxService notificationOutboxService;
    private final AuditService auditService;
    private final WaitlistService waitlistService;
    private final BookingRuleService bookingRuleService;

    public ChangeWorkflowService(
            ActivityApplicationRepository applicationRepository,
            AuthRepository authRepository,
            CampusGateway campusGateway,
            AvailabilityService availabilityService,
            ResourceCatalogService catalogService,
            ResourceCommitmentRepository commitmentRepository,
            ResourceLockRepository lockRepository,
            JdbcTemplate jdbcTemplate,
            NotificationOutboxService notificationOutboxService,
            AuditService auditService,
            WaitlistService waitlistService,
            BookingRuleService bookingRuleService
    ) {
        this.applicationRepository = applicationRepository;
        this.authRepository = authRepository;
        this.campusGateway = campusGateway;
        this.availabilityService = availabilityService;
        this.catalogService = catalogService;
        this.commitmentRepository = commitmentRepository;
        this.lockRepository = lockRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.notificationOutboxService = notificationOutboxService;
        this.auditService = auditService;
        this.waitlistService = waitlistService;
        this.bookingRuleService = bookingRuleService;
    }

    @Transactional
    public ChangeDtos.ChangeRequestView create(
            String actorId,
            UUID applicationId,
            ChangeDtos.CreateChangeRequest request
    ) {
        CampusUser actor = requireUser(actorId);
        ActivityApplicationEntity application = lockApplication(applicationId);
        requireOwner(actor, application);
        if (application.getStatus() != ApplicationStatus.CONFIRMED) {
            throw failure("INVALID_STATUS", "只有已确认活动可以申请变更");
        }
        Integer pending = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM activity_change_request
                WHERE application_id = ? AND status = 'PENDING'
                """,
                Integer.class,
                applicationId
        );
        if (pending != null && pending > 0) {
            throw failure("CHANGE_ALREADY_PENDING", "该活动已有正在审批的变更申请");
        }

        List<ResourceDemandEntity> proposedDemands = buildDemands(request);
        validateProposed(request, proposedDemands, applicationId);
        List<ItemDraft> itemDrafts = compareWithCurrent(application, request);
        boolean needsApproval = itemDrafts.stream()
                .anyMatch(item -> item.approvalStatus() == ApprovalStatus.PENDING);

        UUID changeId = UUID.randomUUID();
        ChangeStatus initialStatus = needsApproval
                ? ChangeStatus.PENDING
                : ChangeStatus.EFFECTIVE;
        jdbcTemplate.update(
                """
                INSERT INTO activity_change_request (
                    id, application_id, requested_by, status, reason,
                    proposed_title, proposed_purpose, proposed_participant_count,
                    proposed_starts_at, proposed_ends_at, decided_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                changeId,
                applicationId,
                actor.id(),
                initialStatus.name(),
                trimToNull(request.reason()),
                request.title().trim(),
                request.purpose().trim(),
                request.participantCount(),
                request.startsAt(),
                request.endsAt(),
                needsApproval ? null : java.sql.Timestamp.from(Instant.now())
        );
        for (ItemDraft item : itemDrafts) {
            jdbcTemplate.update(
                    """
                    INSERT INTO change_request_item (
                        id, change_request_id, item_type,
                        old_resource_key, new_resource_key,
                        old_quantity, new_quantity,
                        old_starts_at, old_ends_at, new_starts_at, new_ends_at,
                        approval_status
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    UUID.randomUUID(),
                    changeId,
                    item.itemType(),
                    item.oldResourceKey(),
                    item.newResourceKey(),
                    item.oldQuantity(),
                    item.newQuantity(),
                    item.oldStartsAt(),
                    item.oldEndsAt(),
                    item.newStartsAt(),
                    item.newEndsAt(),
                    item.approvalStatus().name()
            );
        }

        if (!needsApproval) {
            applyMetadataOnly(application, request);
            notificationOutboxService.publish(
                    applicationId,
                    "CHANGE_EFFECTIVE",
                    application.getOwnerId(),
                    "活动变更已生效",
                    "“" + application.getTitle() + "”的信息变更已立即生效。"
            );
        } else {
            notificationOutboxService.publish(
                    applicationId,
                    "CHANGE_SUBMITTED",
                    application.getOwnerId(),
                    "活动变更已提交",
                    "“" + application.getTitle() + "”的变更申请已提交，等待受影响资源审批。"
            );
        }
        auditService.recordOperation(
                actor.id(),
                "CHANGE_SUBMITTED",
                "ACTIVITY_CHANGE_REQUEST",
                changeId,
                null,
                Map.of("status", initialStatus.name()),
                Map.of("applicationId", applicationId.toString())
        );
        return loadView(changeId);
    }

    @Transactional(readOnly = true)
    public List<ChangeDtos.ChangeRequestView> mine(String actorId, UUID applicationId) {
        CampusUser actor = requireUser(actorId);
        StringBuilder sql = new StringBuilder(
                """
                SELECT id
                FROM activity_change_request
                WHERE 1 = 1
                """
        );
        List<Object> arguments = new ArrayList<>();
        if (!actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            sql.append(" AND requested_by = ?");
            arguments.add(actor.id());
        }
        if (applicationId != null) {
            sql.append(" AND application_id = ?");
            arguments.add(applicationId);
        }
        sql.append(" ORDER BY requested_at DESC");
        return jdbcTemplate.query(
                        sql.toString(),
                        (resultSet, rowNumber) -> resultSet.getObject("id", UUID.class),
                        arguments.toArray()
                )
                .stream()
                .map(this::loadView)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ChangeDtos.ChangeApprovalView> inbox(String actorId) {
        CampusUser actor = requireUser(actorId);
        return jdbcTemplate.query(
                        """
                        SELECT i.id AS item_id, i.change_request_id, c.application_id,
                               c.requested_at, c.proposed_starts_at, c.proposed_ends_at,
                               a.title, a.owner_id,
                               COALESCE(p.display_name, a.owner_id) AS owner_name,
                               i.item_type, i.old_resource_key, i.new_resource_key,
                               i.old_quantity, i.new_quantity,
                               i.old_starts_at, i.old_ends_at, i.new_starts_at, i.new_ends_at,
                               ro.name AS old_resource_name, rn.name AS new_resource_name
                        FROM change_request_item i
                        JOIN activity_change_request c ON c.id = i.change_request_id
                        JOIN activity_applications a ON a.id = c.application_id
                        LEFT JOIN campus_user_projection p ON p.user_id = a.owner_id
                        LEFT JOIN resource_catalog ro ON ro.resource_key = i.old_resource_key
                        LEFT JOIN resource_catalog rn ON rn.resource_key = i.new_resource_key
                        WHERE c.status = 'PENDING'
                          AND i.approval_status = 'PENDING'
                          AND a.status = 'CONFIRMED'
                        ORDER BY c.requested_at, i.item_type, i.new_resource_key
                        """,
                        (resultSet, rowNumber) -> approvalRow(resultSet)
                )
                .stream()
                .filter(row -> canApprove(actor, row))
                .map(this::availabilityAwareView)
                .toList();
    }

    @Transactional
    public ChangeDtos.ChangeRequestView decide(
            String actorId,
            UUID itemId,
            DecisionType decision,
            String reason
    ) {
        CampusUser actor = requireUser(actorId);
        ItemRow item = lockItem(itemId);
        ChangeRow change = lockChange(item.changeRequestId());
        ActivityApplicationEntity application = lockApplication(change.applicationId());
        if (change.status() != ChangeStatus.PENDING) {
            throw failure("CHANGE_ALREADY_CLOSED", "该变更申请已经处理");
        }
        if (item.approvalStatus() != ApprovalStatus.PENDING) {
            throw failure("CHANGE_ITEM_ALREADY_DECIDED", "该变更项已经处理");
        }
        String resourceKey = item.newResourceKey() != null
                ? item.newResourceKey()
                : item.oldResourceKey();
        requireApprover(actor, application.getOwnerId(), resourceKey, item.itemType());
        if (decision != DecisionType.APPROVE) {
            requireReason(reason);
        }

        ApprovalStatus nextItemStatus = switch (decision) {
            case APPROVE -> ApprovalStatus.APPROVED;
            case REJECT -> ApprovalStatus.REJECTED;
            case NEEDS_CHANGE -> ApprovalStatus.NEEDS_CHANGE;
        };
        jdbcTemplate.update(
                """
                UPDATE change_request_item
                SET approval_status = ?,
                    decided_by = ?,
                    decision_reason = ?,
                    decided_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                nextItemStatus.name(),
                actor.id(),
                trimToNull(reason),
                itemId
        );
        if (decision == DecisionType.REJECT || decision == DecisionType.NEEDS_CHANGE) {
            ChangeStatus nextChangeStatus = decision == DecisionType.REJECT
                    ? ChangeStatus.REJECTED
                    : ChangeStatus.NEEDS_CHANGE;
            updateChangeStatus(change.id(), nextChangeStatus, actor.id(), reason);
            auditService.recordOperation(
                    actor.id(),
                    decision == DecisionType.REJECT
                            ? "CHANGE_REJECTED"
                            : "CHANGE_NEEDS_CHANGE",
                    "ACTIVITY_CHANGE_REQUEST",
                    change.id(),
                    Map.of("status", ChangeStatus.PENDING.name()),
                    Map.of("status", nextChangeStatus.name()),
                    Map.of(
                            "applicationId", change.applicationId().toString(),
                            "itemId", itemId.toString()
                    )
            );
            notificationOutboxService.publish(
                    change.applicationId(),
                    decision == DecisionType.REJECT
                            ? "CHANGE_REJECTED"
                            : "CHANGE_NEEDS_CHANGE",
                    change.ownerId(),
                    decision == DecisionType.REJECT
                            ? "活动变更已驳回"
                            : "活动变更需要补正",
                    "“" + change.proposedTitle() + "”的变更申请"
                            + (decision == DecisionType.REJECT ? "已被驳回" : "要求补正")
                            + "：" + reason
            );
            return loadView(change.id());
        }

        Integer remaining = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM change_request_item
                WHERE change_request_id = ?
                  AND approval_status <> 'APPROVED'
                """,
                Integer.class,
                change.id()
        );
        if (remaining != null && remaining > 0) {
            auditService.recordOperation(
                    actor.id(),
                    "CHANGE_ITEM_APPROVED",
                    "ACTIVITY_CHANGE_REQUEST",
                    change.id(),
                    Map.of("itemStatus", ApprovalStatus.PENDING.name()),
                    Map.of("itemStatus", ApprovalStatus.APPROVED.name()),
                    Map.of(
                            "applicationId", change.applicationId().toString(),
                            "itemId", itemId.toString()
                    )
            );
            notificationOutboxService.publish(
                    change.applicationId(),
                    "CHANGE_ITEM_APPROVED",
                    change.ownerId(),
                    "变更审批项已通过",
                    "“" + change.proposedTitle() + "”的部分变更审批已通过，仍在等待其他资源。"
            );
            return loadView(change.id());
        }

        List<ResourceDemandEntity> proposedDemands = reconstructProposedDemands(change, application);
        ChangeDtos.CreateChangeRequest proposed = change.asCreateRequest(proposedDemands);
        try {
            validateProposed(proposed, proposedDemands, application.getId());
            applyResourceChange(application, proposed, proposedDemands);
            updateChangeStatus(change.id(), ChangeStatus.EFFECTIVE, actor.id(), reason);
            notificationOutboxService.publish(
                    application.getId(),
                    "CHANGE_EFFECTIVE",
                    application.getOwnerId(),
                    "活动变更已生效",
                    "“" + proposed.title() + "”的全部变更审批已通过，资源和活动信息已切换。"
            );
            auditService.recordOperation(
                    actor.id(),
                    "CHANGE_EFFECTIVE",
                    "ACTIVITY_CHANGE_REQUEST",
                    change.id(),
                    Map.of("status", ChangeStatus.PENDING.name()),
                    Map.of("status", ChangeStatus.EFFECTIVE.name()),
                    Map.of("applicationId", application.getId().toString())
            );
        } catch (BusinessException exception) {
            updateChangeStatus(change.id(), ChangeStatus.FAILED, actor.id(), exception.getMessage());
            notificationOutboxService.publish(
                    application.getId(),
                    "CHANGE_FAILED",
                    application.getOwnerId(),
                    "活动变更处理失败",
                    "“" + proposed.title() + "”的变更无法生效，原预约保持不变。"
                            + exception.getMessage()
            );
            auditService.recordOperation(
                    actor.id(),
                    "CHANGE_FAILED",
                    "ACTIVITY_CHANGE_REQUEST",
                    change.id(),
                    Map.of("status", ChangeStatus.PENDING.name()),
                    Map.of("status", ChangeStatus.FAILED.name()),
                    Map.of(
                            "applicationId", application.getId().toString(),
                            "reason", exception.getMessage()
                    )
            );
        }
        return loadView(change.id());
    }

    private void validateProposed(
            ChangeDtos.CreateChangeRequest request,
            List<ResourceDemandEntity> proposedDemands,
            UUID excludedApplicationId
    ) {
        if (!request.endsAt().isAfter(request.startsAt())) {
            throw failure("INVALID_TIME_RANGE", "结束时间必须晚于开始时间");
        }
        Set<String> keys = new HashSet<>();
        int venueCount = 0;
        for (ResourceDemandEntity demand : proposedDemands) {
            if (!keys.add(demand.getResourceKey())) {
                throw failure("DUPLICATE_RESOURCE", "同一资源只能出现一次：" + demand.getResourceKey());
            }
            if (!catalogService.isActive(demand.getResourceKey())) {
                throw failure("RESOURCE_DISABLED", "所选资源已停用，请重新选择");
            }
            if (demand.getResourceType() == ResourceType.VENUE) {
                venueCount++;
                CampusVenue venue = campusGateway.requireVenue(demand.getResourceCode());
                if (venue.capacity() < request.participantCount()) {
                    throw failure("CAPACITY_EXCEEDED", "场地容量不足以容纳全部参与者");
                }
            } else {
                campusGateway.requireEquipment(demand.getResourceCode());
            }
        }
        if (venueCount != 1) {
            throw failure("VENUE_REQUIRED", "一张活动申请必须且只能选择一个场地");
        }
        LocalDateTime earliest = null;
        LocalDateTime latest = null;
        LocalDateTime now = LocalDateTime.now();
        for (ResourceDemandEntity demand : proposedDemands) {
            BookingRule rule = bookingRuleService.currentForResource(
                    demand.getResourceKey()
            );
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
        if (earliest != null && request.startsAt().isBefore(earliest)) {
            throw failure("MINIMUM_NOTICE_NOT_MET", "活动开始时间距离当前时间过近");
        }
        if (latest != null && request.startsAt().isAfter(latest)) {
            throw failure("MAXIMUM_ADVANCE_EXCEEDED", "活动开始时间超过允许的最远预约日期");
        }

        ActivityApplicationEntity candidate = new ActivityApplicationEntity(
                "change-precheck",
                request.title().trim(),
                request.purpose().trim(),
                request.participantCount(),
                request.startsAt(),
                request.endsAt()
        );
        proposedDemands.forEach(candidate::addDemand);
        List<String> conflicts = availabilityService.conflicts(candidate, excludedApplicationId);
        if (!conflicts.isEmpty()) {
            throw failure("CHANGE_CONFLICT", String.join("；", conflicts));
        }
        String venueKey = proposedDemands.stream()
                .filter(demand -> demand.getResourceType() == ResourceType.VENUE)
                .findFirst()
                .orElseThrow()
                .getResourceKey();
        BookingRule venueRule = bookingRuleService.currentForResource(venueKey);
        var slots = catalogService.resources(
                request.startsAt().minusMinutes(venueRule.setupBufferMinutes()),
                request.endsAt().plusMinutes(venueRule.cleanupBufferMinutes()),
                excludedApplicationId
        );
        var venue = slots.stream()
                .filter(item -> item.key().equals(venueKey))
                .findFirst()
                .orElse(null);
        if (venue != null && "非开放时段".equals(venue.availabilityMessage())) {
            throw failure("VENUE_OUTSIDE_OPENING_HOURS", venue.name() + " 在所选时段不开放");
        }
    }

    private List<ItemDraft> compareWithCurrent(
            ActivityApplicationEntity application,
            ChangeDtos.CreateChangeRequest request
    ) {
        Map<String, ResourceDemandEntity> oldDemands = application.getDemands().stream()
                .collect(Collectors.toMap(
                        ResourceDemandEntity::getResourceKey,
                        Function.identity(),
                        (left, right) -> left
                ));
        Map<String, ResourceDemandEntity> newDemands = buildDemands(request).stream()
                .collect(Collectors.toMap(
                        ResourceDemandEntity::getResourceKey,
                        Function.identity(),
                        (left, right) -> left
                ));
        List<ItemDraft> items = new ArrayList<>();
        boolean timeChanged = !application.getStartsAt().equals(request.startsAt())
                || !application.getEndsAt().equals(request.endsAt());
        boolean participantChanged = application.getParticipantCount() != request.participantCount();
        if (timeChanged) {
            items.add(new ItemDraft(
                    "TIME",
                    null,
                    null,
                    null,
                    null,
                    application.getStartsAt(),
                    application.getEndsAt(),
                    request.startsAt(),
                    request.endsAt(),
                    ApprovalStatus.APPROVED
            ));
        }

        String oldVenue = firstKey(oldDemands, ResourceType.VENUE);
        String newVenue = firstKey(newDemands, ResourceType.VENUE);
        if (timeChanged || participantChanged || !java.util.Objects.equals(oldVenue, newVenue)) {
            items.add(new ItemDraft(
                    "VENUE",
                    oldVenue,
                    newVenue,
                    1,
                    1,
                    application.getStartsAt(),
                    application.getEndsAt(),
                    request.startsAt(),
                    request.endsAt(),
                    ApprovalStatus.PENDING
            ));
        }

        boolean safetyRequired = com.activityreservation.activity.ScenarioPolicy
                .reviews(application.scenario(), request.participantCount()).containsKey(ActorRole.SAFETY_REVIEWER);
        if (safetyRequired && (participantChanged || timeChanged || !java.util.Objects.equals(oldVenue, newVenue))) {
            items.add(new ItemDraft("SAFETY", oldVenue, newVenue, application.getParticipantCount(),
                    request.participantCount(), application.getStartsAt(), application.getEndsAt(),
                    request.startsAt(), request.endsAt(), ApprovalStatus.PENDING));
        }

        Set<String> equipmentKeys = new HashSet<>();
        oldDemands.keySet().stream()
                .filter(key -> key.startsWith("EQUIPMENT:"))
                .forEach(equipmentKeys::add);
        newDemands.keySet().stream()
                .filter(key -> key.startsWith("EQUIPMENT:"))
                .forEach(equipmentKeys::add);
        for (String key : equipmentKeys.stream().sorted().toList()) {
            ResourceDemandEntity oldDemand = oldDemands.get(key);
            ResourceDemandEntity newDemand = newDemands.get(key);
            Integer oldQuantity = oldDemand == null ? null : oldDemand.getQuantity();
            Integer newQuantity = newDemand == null ? null : newDemand.getQuantity();
            if (timeChanged || !java.util.Objects.equals(oldQuantity, newQuantity)) {
                items.add(new ItemDraft(
                        "EQUIPMENT",
                        oldDemand == null ? null : oldDemand.getResourceKey(),
                        newDemand == null ? null : newDemand.getResourceKey(),
                        oldQuantity,
                        newQuantity,
                        application.getStartsAt(),
                        application.getEndsAt(),
                        request.startsAt(),
                        request.endsAt(),
                        ApprovalStatus.PENDING
                ));
            }
        }
        return items;
    }

    private List<ResourceDemandEntity> reconstructProposedDemands(
            ChangeRow change,
            ActivityApplicationEntity application
    ) {
        String venueKey = application.getDemands().stream()
                .filter(demand -> demand.getResourceType() == ResourceType.VENUE)
                .map(ResourceDemandEntity::getResourceKey)
                .findFirst()
                .orElseThrow();
        Map<String, Integer> equipment = new LinkedHashMap<>();
        application.getDemands().stream()
                .filter(demand -> demand.getResourceType() == ResourceType.EQUIPMENT)
                .forEach(demand -> equipment.put(demand.getResourceKey(), demand.getQuantity()));

        List<ItemRow> items = loadItems(change.id());
        for (ItemRow item : items) {
            if ("VENUE".equals(item.itemType()) && item.newResourceKey() != null) {
                venueKey = item.newResourceKey();
            }
            if ("EQUIPMENT".equals(item.itemType())) {
                if (item.oldResourceKey() != null) {
                    equipment.remove(item.oldResourceKey());
                }
                if (item.newResourceKey() != null && item.newQuantity() != null) {
                    equipment.put(item.newResourceKey(), item.newQuantity());
                }
            }
        }

        List<ResourceDemandEntity> demands = new ArrayList<>();
        ResourceType venueType = ResourceType.VENUE;
        demands.add(new ResourceDemandEntity(
                venueType,
                code(venueKey),
                1,
                change.proposedStartsAt(),
                change.proposedEndsAt()
        ));
        equipment.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> demands.add(new ResourceDemandEntity(
                        ResourceType.EQUIPMENT,
                        code(entry.getKey()),
                        entry.getValue(),
                        change.proposedStartsAt(),
                        change.proposedEndsAt()
                )));
        return demands;
    }

    private void applyResourceChange(
            ActivityApplicationEntity application,
            ChangeDtos.CreateChangeRequest request,
            List<ResourceDemandEntity> proposedDemands
    ) {
        ResourceCommitmentEntity oldCommitment = commitmentRepository
                .findByApplicationIdAndStatus(application.getId(), CommitmentStatus.ACTIVE)
                .orElseThrow(() -> failure("ACTIVE_COMMITMENT_MISSING", "原活动没有有效资源承诺"));
        Set<String> lockKeys = new HashSet<>();
        oldCommitment.getAllocations().forEach(allocation -> lockKeys.add(allocation.getResourceKey()));
        proposedDemands.forEach(demand -> lockKeys.add(demand.getResourceKey()));
        List<String> sortedKeys = lockKeys.stream().sorted().toList();
        var locked = lockRepository.lockAll(sortedKeys);
        if (locked.size() != sortedKeys.size()) {
            throw failure("RESOURCE_LOCK_MISSING", "资源锁记录不完整，请检查校园资源初始化");
        }
        validateProposed(request, proposedDemands, application.getId());
        List<String> conflicts = new ArrayList<>();
        String evidence = availabilityService.verifySourcesForDemands(proposedDemands, conflicts);
        if (!conflicts.isEmpty()) throw failure("CHANGE_CONFLICT", String.join("；", conflicts));
        application.setSourceEvidence(evidence);

        application.applyConfirmedChange(
                request.title().trim(),
                request.purpose().trim(),
                request.participantCount(),
                request.startsAt(),
                request.endsAt(),
                proposedDemands
        );
        oldCommitment.release();
        commitmentRepository.flush();

        ResourceCommitmentEntity replacement = new ResourceCommitmentEntity(application.getId());
        proposedDemands.stream()
                .sorted(Comparator.comparing(ResourceDemandEntity::getResourceKey))
                .forEach(demand -> {
                    BookingRule rule = bookingRuleService.currentForResource(
                            demand.getResourceKey()
                    );
                    replacement.addAllocation(new ResourceAllocationEntity(
                            demand.getResourceKey(),
                            demand.getQuantity(),
                            demand.getStartsAt().minusMinutes(
                                    rule.setupBufferMinutes()
                            ),
                            demand.getEndsAt().plusMinutes(
                                    rule.cleanupBufferMinutes()
                            )
                    ));
                });
        commitmentRepository.saveAndFlush(replacement);
        bookingRuleService.saveSnapshot(application.getId());
        waitlistService.matchReleasedAllocations(oldCommitment.getAllocations());
    }

    private void applyMetadataOnly(
            ActivityApplicationEntity application,
            ChangeDtos.CreateChangeRequest request
    ) {
        List<ResourceDemandEntity> replacement = buildDemands(request);
        application.applyConfirmedChange(
                request.title().trim(),
                request.purpose().trim(),
                request.participantCount(),
                request.startsAt(),
                request.endsAt(),
                replacement
        );
    }

    private List<ResourceDemandEntity> buildDemands(ChangeDtos.CreateChangeRequest request) {
        return request.demands().stream()
                .map(demand -> new ResourceDemandEntity(
                        demand.resourceType(),
                        demand.resourceCode(),
                        demand.quantity(),
                        request.startsAt(),
                        request.endsAt()
                ))
                .toList();
    }

    private ChangeDtos.ChangeApprovalView availabilityAwareView(RawApprovalRow row) {
        String resourceKey = row.newResourceKey() != null
                ? row.newResourceKey()
                : row.oldResourceKey();
        boolean available = true;
        String message = "移除资源，无需新增占用";
        if (row.newResourceKey() != null) {
            LocalDateTime startsAt = row.newStartsAt() == null
                    ? row.proposedStartsAt()
                    : row.newStartsAt();
            LocalDateTime endsAt = row.newEndsAt() == null
                    ? row.proposedEndsAt()
                    : row.newEndsAt();
            if (resourceKey.startsWith("VENUE:")) {
                String venueCode = code(resourceKey);
                CampusVenue venue = campusGateway.requireVenue(venueCode);
                boolean insideOpeningHours = withinVenueOpeningHours(venue, startsAt, endsAt);
                boolean unoccupied = availabilityService.venueAvailable(
                        venueCode,
                        startsAt,
                        endsAt,
                        row.applicationId()
                );
                available = insideOpeningHours && unoccupied;
                message = !insideOpeningHours
                        ? "非开放时段"
                        : !unoccupied ? "已被占用" : "可用";
            } else {
                String code = code(resourceKey);
                int required = row.newQuantity() == null ? 1 : row.newQuantity();
                int availableQuantity = availabilityService.availableQuantity(
                        code,
                        startsAt,
                        endsAt,
                        row.applicationId()
                );
                available = availableQuantity >= required;
                message = available
                        ? "库存充足，可用 " + availableQuantity + " 件"
                        : "库存不足，可用 " + availableQuantity + " 件，需要 " + required + " 件";
            }
        }
        return new ChangeDtos.ChangeApprovalView(
                row.itemId(),
                row.changeRequestId(),
                row.applicationId(),
                row.applicationTitle(),
                row.ownerId(),
                row.ownerName(),
                row.itemType(),
                resourceKey,
                requiredRoleEnum(resourceKey, row.itemType()).name(),
                row.oldResourceName(),
                row.newResourceName(),
                row.oldQuantity(),
                row.newQuantity(),
                row.oldStartsAt(),
                row.oldEndsAt(),
                row.newStartsAt(),
                row.newEndsAt(),
                ApprovalStatus.PENDING,
                available,
                message,
                row.requestedAt()
        );
    }

    private ChangeDtos.ChangeRequestView loadView(UUID changeId) {
        ChangeRow change = findChange(changeId);
        List<ChangeDtos.ChangeItemView> items = loadItems(changeId).stream()
                .map(this::itemView)
                .toList();
        return new ChangeDtos.ChangeRequestView(
                change.id(),
                change.applicationId(),
                change.applicationTitle(),
                change.ownerId(),
                change.ownerName(),
                change.status(),
                change.reason(),
                change.proposedTitle(),
                change.proposedPurpose(),
                change.proposedParticipantCount(),
                change.proposedStartsAt(),
                change.proposedEndsAt(),
                change.requestedAt(),
                change.decidedAt(),
                items
        );
    }

    private ChangeDtos.ChangeItemView itemView(ItemRow item) {
        String resourceKey = item.newResourceKey() != null
                ? item.newResourceKey()
                : item.oldResourceKey();
        return new ChangeDtos.ChangeItemView(
                item.id(),
                item.itemType(),
                item.oldResourceKey(),
                item.newResourceKey(),
                item.oldResourceName(),
                item.newResourceName(),
                item.oldQuantity(),
                item.newQuantity(),
                item.oldStartsAt(),
                item.oldEndsAt(),
                item.newStartsAt(),
                item.newEndsAt(),
                item.approvalStatus(),
                "TIME".equals(item.itemType()) ? null : requiredRoleEnum(resourceKey, item.itemType()).name(),
                item.decidedBy(),
                item.decidedAt()
        );
    }

    private ChangeRow findChange(UUID changeId) {
        return jdbcTemplate.query(
                        """
                        SELECT c.*, a.title AS application_title, a.owner_id,
                               COALESCE(p.display_name, a.owner_id) AS owner_name
                        FROM activity_change_request c
                        JOIN activity_applications a ON a.id = c.application_id
                        LEFT JOIN campus_user_projection p ON p.user_id = a.owner_id
                        WHERE c.id = ?
                        """,
                        (resultSet, rowNumber) -> changeRow(resultSet),
                        changeId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "CHANGE_NOT_FOUND",
                        "活动变更申请不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private ChangeRow lockChange(UUID changeId) {
        return jdbcTemplate.query(
                        """
                        SELECT c.*, a.title AS application_title, a.owner_id,
                               COALESCE(p.display_name, a.owner_id) AS owner_name
                        FROM activity_change_request c
                        JOIN activity_applications a ON a.id = c.application_id
                        LEFT JOIN campus_user_projection p ON p.user_id = a.owner_id
                        WHERE c.id = ?
                        FOR UPDATE OF c
                        """,
                        (resultSet, rowNumber) -> changeRow(resultSet),
                        changeId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "CHANGE_NOT_FOUND",
                        "活动变更申请不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private List<ItemRow> loadItems(UUID changeId) {
        return jdbcTemplate.query(
                """
                SELECT i.*, ro.name AS old_resource_name, rn.name AS new_resource_name
                FROM change_request_item i
                LEFT JOIN resource_catalog ro ON ro.resource_key = i.old_resource_key
                LEFT JOIN resource_catalog rn ON rn.resource_key = i.new_resource_key
                WHERE i.change_request_id = ?
                ORDER BY i.item_type, COALESCE(i.new_resource_key, i.old_resource_key)
                """,
                (resultSet, rowNumber) -> itemRow(resultSet),
                changeId
        );
    }

    private ItemRow lockItem(UUID itemId) {
        return jdbcTemplate.query(
                        """
                        SELECT i.*, NULL AS old_resource_name, NULL AS new_resource_name
                        FROM change_request_item i
                        WHERE i.id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> itemRow(resultSet),
                        itemId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "CHANGE_ITEM_NOT_FOUND",
                        "变更审批项不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private RawApprovalRow approvalRow(ResultSet resultSet) throws SQLException {
        return new RawApprovalRow(
                resultSet.getObject("item_id", UUID.class),
                resultSet.getObject("change_request_id", UUID.class),
                resultSet.getObject("application_id", UUID.class),
                resultSet.getString("title"),
                resultSet.getString("owner_id"),
                resultSet.getString("owner_name"),
                resultSet.getString("item_type"),
                resultSet.getString("old_resource_key"),
                resultSet.getString("new_resource_key"),
                resultSet.getObject("old_quantity", Integer.class),
                resultSet.getObject("new_quantity", Integer.class),
                resultSet.getObject("old_starts_at", LocalDateTime.class),
                resultSet.getObject("old_ends_at", LocalDateTime.class),
                resultSet.getObject("new_starts_at", LocalDateTime.class),
                resultSet.getObject("new_ends_at", LocalDateTime.class),
                resultSet.getString("old_resource_name"),
                resultSet.getString("new_resource_name"),
                toInstant(resultSet, "requested_at"),
                resultSet.getObject("proposed_starts_at", LocalDateTime.class),
                resultSet.getObject("proposed_ends_at", LocalDateTime.class)
        );
    }

    private ChangeRow changeRow(ResultSet resultSet) throws SQLException {
        return new ChangeRow(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("application_id", UUID.class),
                resultSet.getString("application_title"),
                resultSet.getString("owner_id"),
                resultSet.getString("owner_name"),
                ChangeStatus.valueOf(resultSet.getString("status")),
                resultSet.getString("reason"),
                resultSet.getString("proposed_title"),
                resultSet.getString("proposed_purpose"),
                resultSet.getInt("proposed_participant_count"),
                resultSet.getObject("proposed_starts_at", LocalDateTime.class),
                resultSet.getObject("proposed_ends_at", LocalDateTime.class),
                toInstant(resultSet, "requested_at"),
                toInstant(resultSet, "decided_at")
        );
    }

    private ItemRow itemRow(ResultSet resultSet) throws SQLException {
        return new ItemRow(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("change_request_id", UUID.class),
                resultSet.getString("item_type"),
                resultSet.getString("old_resource_key"),
                resultSet.getString("new_resource_key"),
                resultSet.getString("old_resource_name"),
                resultSet.getString("new_resource_name"),
                resultSet.getObject("old_quantity", Integer.class),
                resultSet.getObject("new_quantity", Integer.class),
                resultSet.getObject("old_starts_at", LocalDateTime.class),
                resultSet.getObject("old_ends_at", LocalDateTime.class),
                resultSet.getObject("new_starts_at", LocalDateTime.class),
                resultSet.getObject("new_ends_at", LocalDateTime.class),
                ApprovalStatus.valueOf(resultSet.getString("approval_status")),
                resultSet.getString("decided_by"),
                toInstant(resultSet, "decided_at")
        );
    }

    private void updateChangeStatus(
            UUID changeId,
            ChangeStatus status,
            String actorId,
            String reason
    ) {
        jdbcTemplate.update(
                """
                UPDATE activity_change_request
                SET status = ?, reason = ?, decided_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                status.name(),
                trimToNull(reason),
                changeId
        );
    }

    private boolean canApprove(CampusUser actor, RawApprovalRow row) {
        String resourceKey = row.newResourceKey() != null
                ? row.newResourceKey()
                : row.oldResourceKey();
        if (actor.id().equals(row.ownerId())) {
            return false;
        }
        ActorRole role = requiredRoleEnum(resourceKey, row.itemType());
        return (actor.hasRole(role) || actor.hasRole(ActorRole.SYSTEM_ADMIN))
                && (role == ActorRole.SAFETY_REVIEWER || actor.canManage(resourceKey));
    }

    private void requireApprover(CampusUser actor, String ownerId, String resourceKey, String itemType) {
        if (actor.id().equals(ownerId)) {
            throw new BusinessException(
                    "SELF_APPROVAL_DENIED",
                    "活动创建人不能审批自己的变更申请",
                    HttpStatus.FORBIDDEN
            );
        }
        ActorRole role = requiredRoleEnum(resourceKey, itemType);
        if (!actor.hasRole(role) && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "APPROVER_ROLE_MISMATCH",
                    "当前角色不能处理该变更审批",
                    HttpStatus.FORBIDDEN
            );
        }
        if (role != ActorRole.SAFETY_REVIEWER && !actor.canManage(resourceKey)) {
            throw new BusinessException(
                    "RESOURCE_SCOPE_DENIED",
                    "该资源不在当前账号的管理范围内",
                    HttpStatus.FORBIDDEN
            );
        }
    }

    private ActorRole requiredRoleEnum(String resourceKey, String itemType) {
        if ("SAFETY".equals(itemType)) return ActorRole.SAFETY_REVIEWER;
        return resourceKey != null && resourceKey.startsWith("VENUE:")
                ? ActorRole.VENUE_APPROVER
                : ActorRole.EQUIPMENT_ADMIN;
    }

    private String firstKey(Map<String, ResourceDemandEntity> demands, ResourceType type) {
        return demands.values().stream()
                .filter(demand -> demand.getResourceType() == type)
                .map(ResourceDemandEntity::getResourceKey)
                .findFirst()
                .orElse(null);
    }

    private String code(String resourceKey) {
        return resourceKey.substring(resourceKey.indexOf(':') + 1);
    }

    private boolean withinVenueOpeningHours(
            CampusVenue venue,
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
        if (!startsAt.toLocalDate().equals(endsAt.toLocalDate())) {
            return false;
        }
        LocalTime openingTime = LocalTime.parse(venue.openingTime());
        LocalTime closingTime = LocalTime.parse(venue.closingTime());
        return !startsAt.toLocalTime().isBefore(openingTime)
                && !endsAt.toLocalTime().isAfter(closingTime);
    }

    private void requireOwner(CampusUser actor, ActivityApplicationEntity application) {
        if (!actor.id().equals(application.getOwnerId())
                && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "NOT_APPLICATION_OWNER",
                    "只有活动负责人可以申请变更",
                    HttpStatus.FORBIDDEN
            );
        }
    }

    private CampusUser requireUser(String actorId) {
        return authRepository.findUser(actorId)
                .orElseThrow(() -> new BusinessException(
                        "USER_NOT_FOUND",
                        "用户不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private ActivityApplicationEntity lockApplication(UUID applicationId) {
        return applicationRepository.findByIdForUpdate(applicationId)
                .orElseThrow(() -> new BusinessException(
                        "APPLICATION_NOT_FOUND",
                        "活动申请不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private void requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw failure("REASON_REQUIRED", "驳回或要求补正时必须填写原因");
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private BusinessException failure(String code, String message) {
        return new BusinessException(code, message, HttpStatus.CONFLICT);
    }

    private Instant toInstant(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private record ItemDraft(
            String itemType,
            String oldResourceKey,
            String newResourceKey,
            Integer oldQuantity,
            Integer newQuantity,
            LocalDateTime oldStartsAt,
            LocalDateTime oldEndsAt,
            LocalDateTime newStartsAt,
            LocalDateTime newEndsAt,
            ApprovalStatus approvalStatus
    ) {
    }

    private record ChangeRow(
            UUID id,
            UUID applicationId,
            String applicationTitle,
            String ownerId,
            String ownerName,
            ChangeStatus status,
            String reason,
            String proposedTitle,
            String proposedPurpose,
            int proposedParticipantCount,
            LocalDateTime proposedStartsAt,
            LocalDateTime proposedEndsAt,
            Instant requestedAt,
            Instant decidedAt
    ) {
        private ChangeDtos.CreateChangeRequest asCreateRequest(
                List<ResourceDemandEntity> demands
        ) {
            return new ChangeDtos.CreateChangeRequest(
                    proposedTitle,
                    proposedPurpose,
                    proposedParticipantCount,
                    proposedStartsAt,
                    proposedEndsAt,
                    demands.stream()
                            .map(demand -> new ChangeDtos.DemandRequest(
                                    demand.getResourceType(),
                                    demand.getResourceCode(),
                                    demand.getQuantity()
                            ))
                            .toList(),
                    reason
            );
        }
    }

    private record ItemRow(
            UUID id,
            UUID changeRequestId,
            String itemType,
            String oldResourceKey,
            String newResourceKey,
            String oldResourceName,
            String newResourceName,
            Integer oldQuantity,
            Integer newQuantity,
            LocalDateTime oldStartsAt,
            LocalDateTime oldEndsAt,
            LocalDateTime newStartsAt,
            LocalDateTime newEndsAt,
            ApprovalStatus approvalStatus,
            String decidedBy,
            Instant decidedAt
    ) {
    }

    private record RawApprovalRow(
            UUID itemId,
            UUID changeRequestId,
            UUID applicationId,
            String applicationTitle,
            String ownerId,
            String ownerName,
            String itemType,
            String oldResourceKey,
            String newResourceKey,
            Integer oldQuantity,
            Integer newQuantity,
            LocalDateTime oldStartsAt,
            LocalDateTime oldEndsAt,
            LocalDateTime newStartsAt,
            LocalDateTime newEndsAt,
            String oldResourceName,
            String newResourceName,
            Instant requestedAt,
            LocalDateTime proposedStartsAt,
            LocalDateTime proposedEndsAt
    ) {
    }
}
