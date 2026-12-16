package com.activityreservation.activity;

import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.approval.ApprovalTaskRepository;
import com.activityreservation.audit.AuditService;
import com.activityreservation.auth.AuthRepository;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.booking.BookingRule;
import com.activityreservation.campus.CampusGateway;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.campus.CampusVenue;
import com.activityreservation.catalog.ResourceCatalogDtos;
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
import com.activityreservation.domain.CommitmentStatus;
import com.activityreservation.domain.DecisionType;
import com.activityreservation.domain.ResourceType;
import com.activityreservation.notification.NotificationOutboxService;
import com.activityreservation.waitlist.WaitlistService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ActivityWorkflowService {

    private final ActivityApplicationRepository applicationRepository;
    private final ApprovalTaskRepository taskRepository;
    private final ResourceCommitmentRepository commitmentRepository;
    private final ResourceLockRepository lockRepository;
    private final AvailabilityService availabilityService;
    private final CampusGateway campusGateway;
    private final AuthRepository authRepository;
    private final ResourceCatalogService resourceCatalogService;
    private final JdbcTemplate jdbcTemplate;
    private final NotificationOutboxService notificationOutboxService;
    private final AuditService auditService;
    private final BookingRuleService bookingRuleService;
    private final WaitlistService waitlistService;

    public ActivityWorkflowService(
            ActivityApplicationRepository applicationRepository,
            ApprovalTaskRepository taskRepository,
            ResourceCommitmentRepository commitmentRepository,
            ResourceLockRepository lockRepository,
            AvailabilityService availabilityService,
            CampusGateway campusGateway,
            AuthRepository authRepository,
            ResourceCatalogService resourceCatalogService,
            JdbcTemplate jdbcTemplate,
            NotificationOutboxService notificationOutboxService,
            AuditService auditService,
            BookingRuleService bookingRuleService,
            WaitlistService waitlistService
    ) {
        this.applicationRepository = applicationRepository;
        this.taskRepository = taskRepository;
        this.commitmentRepository = commitmentRepository;
        this.lockRepository = lockRepository;
        this.availabilityService = availabilityService;
        this.campusGateway = campusGateway;
        this.authRepository = authRepository;
        this.resourceCatalogService = resourceCatalogService;
        this.jdbcTemplate = jdbcTemplate;
        this.notificationOutboxService = notificationOutboxService;
        this.auditService = auditService;
        this.bookingRuleService = bookingRuleService;
        this.waitlistService = waitlistService;
    }

    @Transactional
    public ActivityDtos.ApplicationView create(String actorId, ActivityDtos.CreateRequest request) {
        CampusUser actor = requireUser(actorId);
        requireRole(actor, ActorRole.ACTIVITY_OWNER);
        validateRequest(request);

        ActivityApplicationEntity application = new ActivityApplicationEntity(
                actor.id(),
                request.title().trim(),
                request.purpose().trim(),
                request.participantCount(),
                request.startsAt(),
                request.endsAt()
        );
        applyScenario(application, request);
        validateDemands(request);
        validateBookingWindow(request);
        for (ResourceDemandEntity demand : buildDemands(request)) {
            application.addDemand(demand);
        }

        validateVenueOpeningHours(application);
        List<String> conflicts = availabilityService.conflicts(application);
        if (!conflicts.isEmpty()) {
            throw failure("PRECHECK_CONFLICT", String.join("；", conflicts));
        }
        applicationRepository.saveAndFlush(application);
        auditService.recordStatusChange(
                application.getId(),
                null,
                ApplicationStatus.DRAFT,
                actor.id(),
                "创建活动申请"
        );
        auditService.recordOperation(
                actor.id(),
                "APPLICATION_CREATED",
                "ACTIVITY_APPLICATION",
                application.getId(),
                null,
                Map.of("status", ApplicationStatus.DRAFT.name()),
                Map.of("title", application.getTitle())
        );
        return view(application);
    }

    @Transactional
    public ActivityDtos.ApplicationView updateDraft(
            String actorId,
            UUID applicationId,
            ActivityDtos.CreateRequest request
    ) {
        ActivityApplicationEntity application = lockApplication(applicationId);
        requireOwner(actorId, application);
        if (application.getStatus() != ApplicationStatus.DRAFT
                && application.getStatus() != ApplicationStatus.NEEDS_CHANGE
                && application.getStatus() != ApplicationStatus.CONFLICT_PENDING) {
            throw failure("INVALID_STATUS", "只有草稿、需补正或冲突待处理的申请可以编辑");
        }
        validateRequest(request);
        validateDemands(request);
        validateBookingWindow(request);
        List<ResourceDemandEntity> replacementDemands = buildDemands(request);
        ApplicationStatus previousStatus = application.getStatus();
        cancelOpenTasks(applicationId, actorId, "申请人修改了活动信息，原审批任务失效");
        applyScenario(application, request);
        application.updateDraft(
                request.title().trim(),
                request.purpose().trim(),
                request.participantCount(),
                request.startsAt(),
                request.endsAt(),
                replacementDemands
        );
        application.setStatus(ApplicationStatus.DRAFT);
        auditService.recordStatusChange(
                applicationId,
                previousStatus,
                ApplicationStatus.DRAFT,
                actorId,
                "申请人修改申请内容"
        );
        auditService.recordOperation(
                actorId,
                "APPLICATION_REVISED",
                "ACTIVITY_APPLICATION",
                applicationId,
                Map.of("status", previousStatus.name()),
                Map.of("status", ApplicationStatus.DRAFT.name()),
                Map.of("title", application.getTitle())
        );
        validateVenueOpeningHours(application);
        List<String> conflicts = availabilityService.conflicts(application);
        if (!conflicts.isEmpty()) {
            throw failure("PRECHECK_CONFLICT", String.join("；", conflicts));
        }
        return view(application);
    }

    public List<ActivityDtos.Contact> contacts(String actorId) {
        requireRole(requireUser(actorId), ActorRole.ACTIVITY_OWNER);
        return jdbcTemplate.query("""
                SELECT p.user_id,p.display_name,p.department FROM campus_user_projection p
                JOIN campus_user_role r ON p.user_id=r.user_id
                WHERE p.active AND r.role='ACTIVITY_OWNER' ORDER BY p.display_name
                """, (rs,n) -> new ActivityDtos.Contact(rs.getString(1),rs.getString(2),rs.getString(3)));
    }

    private void applyScenario(ActivityApplicationEntity application, ActivityDtos.CreateRequest request) {
        CampusUser owner = requireUser(application.getOwnerId());
        var scenario = request.scenario() == null ? ActivityDtos.Scenario.standard(owner.id()) : request.scenario();
        String onsite = scenario.onsiteId() == null || scenario.onsiteId().isBlank() ? owner.id() : scenario.onsiteId();
        requireRole(requireUser(onsite), ActorRole.ACTIVITY_OWNER);
        application.setScenario(scenario, owner.department(), onsite);
    }

    private void validateDemands(ActivityDtos.CreateRequest request) {
        Set<String> resourceKeys = new HashSet<>();
        int venueCount = 0;
        for (ActivityDtos.DemandRequest demandRequest : request.demands()) {
            String resourceKey = demandRequest.resourceType().name() + ":" + demandRequest.resourceCode();
            if (!resourceKeys.add(resourceKey)) {
                throw failure("DUPLICATE_RESOURCE", "同一资源只能出现一次：" + resourceKey);
            }
            if (!resourceCatalogService.isActive(resourceKey)) {
                throw failure("RESOURCE_DISABLED", "所选资源已停用，请重新选择");
            }
            if (demandRequest.resourceType() == ResourceType.VENUE) {
                venueCount++;
                CampusVenue venue = campusGateway.requireVenue(demandRequest.resourceCode());
                if (venue.capacity() < request.participantCount()) {
                    throw failure("CAPACITY_EXCEEDED", "场地容量不足以容纳全部参与者");
                }
            } else {
                campusGateway.requireEquipment(demandRequest.resourceCode());
            }
        }
        if (venueCount != 1) {
            throw failure("VENUE_REQUIRED", "一张活动申请必须且只能选择一个场地");
        }
    }

    private List<ResourceDemandEntity> buildDemands(ActivityDtos.CreateRequest request) {
        return request.demands().stream()
                .map(demandRequest -> new ResourceDemandEntity(
                        demandRequest.resourceType(),
                        demandRequest.resourceCode(),
                        demandRequest.quantity(),
                        request.startsAt(),
                        request.endsAt()
                ))
                .toList();
    }

    private void validateVenueOpeningHours(ActivityApplicationEntity application) {
        for (ResourceDemandEntity demand : application.getDemands()) {
            if (demand.getResourceType() != ResourceType.VENUE) {
                continue;
            }
            BookingRule rule = bookingRuleService.currentForResource(
                    demand.getResourceKey()
            );
            List<ResourceCatalogDtos.ResourceView> slots = resourceCatalogService.resources(
                    application.getStartsAt().minusMinutes(rule.setupBufferMinutes()),
                    application.getEndsAt().plusMinutes(rule.cleanupBufferMinutes())
            );
            ResourceCatalogDtos.ResourceView venue = slots.stream()
                    .filter(item -> item.key().equals(demand.getResourceKey()))
                    .findFirst()
                    .orElse(null);
            if (venue != null && "非开放时段".equals(venue.availabilityMessage())) {
                throw failure(
                        "VENUE_OUTSIDE_OPENING_HOURS",
                        venue.name() + " 在所选时段不开放"
                );
            }
        }
    }

    @Transactional
    public ActivityDtos.ApplicationView submit(String actorId, UUID applicationId) {
        ActivityApplicationEntity application = lockApplication(applicationId);
        requireOwner(actorId, application);
        if (application.getStatus() != ApplicationStatus.DRAFT) {
            throw failure("INVALID_STATUS", "只有草稿申请可以提交");
        }
        validateBookingWindow(application);
        List<String> conflicts = availabilityService.conflicts(application);
        if (!conflicts.isEmpty()) {
            throw failure("PRECHECK_CONFLICT", String.join("；", conflicts));
        }
        bookingRuleService.saveSnapshot(applicationId);

        cancelOpenTasks(applicationId, actorId, "申请重新提交，旧审批任务失效");
        int payloadVersion = Math.toIntExact(application.getEntityVersion() + 1);
        List<ApprovalTaskEntity> createdTasks = new ArrayList<>();
        for (ResourceDemandEntity demand : application.getDemands()) {
            ActorRole requiredRole = demand.getResourceType() == ResourceType.VENUE
                    ? ActorRole.VENUE_APPROVER
                    : ActorRole.EQUIPMENT_ADMIN;
            createdTasks.add(taskRepository.save(new ApprovalTaskEntity(
                    application.getId(),
                    demand.getResourceType(),
                    demand.getResourceKey(),
                    requiredRole,
                    payloadVersion
            ).basedOn(demand.getResourceType() == ResourceType.VENUE
                    ? "场地审核 · 开放时段、容量和教务排课" : "设备审核 · 数量、库存和维护状态")));
        }
        var venue = application.getDemands().stream()
                .filter(d -> d.getResourceType() == ResourceType.VENUE).findFirst().orElseThrow();
        ScenarioPolicy.reviews(application.scenario(), application.getParticipantCount()).forEach((role, basis) ->
                createdTasks.add(taskRepository.save(new ApprovalTaskEntity(applicationId, ResourceType.VENUE,
                        venue.getResourceKey(), role, payloadVersion).basedOn(basis))));
        taskRepository.flush();
        for (ApprovalTaskEntity task : createdTasks) {
            auditService.recordApprovalCreated(task);
        }
        application.setStatus(ApplicationStatus.PENDING_APPROVAL);
        auditService.recordStatusChange(
                applicationId,
                ApplicationStatus.DRAFT,
                ApplicationStatus.PENDING_APPROVAL,
                actorId,
                "提交活动申请"
        );
        auditService.recordOperation(
                actorId,
                "APPLICATION_SUBMITTED",
                "ACTIVITY_APPLICATION",
                applicationId,
                Map.of("status", ApplicationStatus.DRAFT.name()),
                Map.of("status", ApplicationStatus.PENDING_APPROVAL.name()),
                Map.of("taskCount", createdTasks.size(), "basis", createdTasks.stream().map(ApprovalTaskEntity::getBasis).toList())
        );
        notificationOutboxService.publish(
                application.getId(),
                "APPLICATION_SUBMITTED",
                application.getOwnerId(),
                "活动申请已提交",
                "“" + application.getTitle() + "”已提交，正在等待相关审批。"
        );
        return view(application);
    }

    @Transactional
    public ActivityDtos.ApplicationView decide(
            String actorId,
            UUID taskId,
            ActivityDtos.DecisionRequest request
    ) {
        CampusUser actor = requireUser(actorId);
        ApprovalTaskEntity task = taskRepository.findByIdForUpdate(taskId)
                .orElseThrow(() -> new BusinessException("TASK_NOT_FOUND", "审批任务不存在", HttpStatus.NOT_FOUND));
        if (task.getStatus() != ApprovalStatus.PENDING) {
            throw failure("TASK_ALREADY_DECIDED", "该审批任务已经处理");
        }
        ActivityApplicationEntity application = lockApplication(task.getApplicationId());
        requireApprover(actor, task, application.getOwnerId());
        if (application.getStatus() != ApplicationStatus.PENDING_APPROVAL) {
            throw failure("INVALID_STATUS", "申请当前不处于待审批状态");
        }

        if (request.decision() == DecisionType.NEEDS_CHANGE) {
            requireReason(request.reason());
            task.decide(ApprovalStatus.NEEDS_CHANGE, actor.id(), request.reason());
            auditService.recordApprovalDecided(task);
            cancelOtherOpenTasks(task, actor.id(), "本轮审批已要求补正");
            application.setStatus(ApplicationStatus.NEEDS_CHANGE);
            auditService.recordStatusChange(
                    application.getId(),
                    ApplicationStatus.PENDING_APPROVAL,
                    ApplicationStatus.NEEDS_CHANGE,
                    actor.id(),
                    request.reason()
            );
            auditService.recordOperation(
                    actor.id(),
                    "APPROVAL_NEEDS_CHANGE",
                    "ACTIVITY_APPLICATION",
                    application.getId(),
                    Map.of("status", ApplicationStatus.PENDING_APPROVAL.name()),
                    Map.of("status", ApplicationStatus.NEEDS_CHANGE.name()),
                    Map.of("resourceKey", task.getResourceKey(), "taskId", task.getId().toString())
            );
            notificationOutboxService.publish(
                    application.getId(),
                    "APPLICATION_NEEDS_CHANGE",
                    application.getOwnerId(),
                    "活动申请需要补正",
                    "“" + application.getTitle() + "”的"
                            + resourceDisplayName(task.getResourceKey())
                            + "审批要求补正：" + request.reason()
            );
            return view(application);
        }
        if (request.decision() == DecisionType.REJECT) {
            requireReason(request.reason());
            task.decide(ApprovalStatus.REJECTED, actor.id(), request.reason());
            auditService.recordApprovalDecided(task);
            cancelOtherOpenTasks(task, actor.id(), "本轮审批已驳回");
            application.setStatus(ApplicationStatus.REJECTED);
            auditService.recordStatusChange(
                    application.getId(),
                    ApplicationStatus.PENDING_APPROVAL,
                    ApplicationStatus.REJECTED,
                    actor.id(),
                    request.reason()
            );
            auditService.recordOperation(
                    actor.id(),
                    "APPROVAL_REJECTED",
                    "ACTIVITY_APPLICATION",
                    application.getId(),
                    Map.of("status", ApplicationStatus.PENDING_APPROVAL.name()),
                    Map.of("status", ApplicationStatus.REJECTED.name()),
                    Map.of("resourceKey", task.getResourceKey(), "taskId", task.getId().toString())
            );
            notificationOutboxService.publish(
                    application.getId(),
                    "APPLICATION_REJECTED",
                    application.getOwnerId(),
                    "活动申请已驳回",
                    "“" + application.getTitle() + "”的"
                            + resourceDisplayName(task.getResourceKey())
                            + "审批未通过：" + request.reason()
            );
            return view(application);
        }

        task.decide(ApprovalStatus.APPROVED, actor.id(), request.reason());
        auditService.recordApprovalDecided(task);
        auditService.recordOperation(
                actor.id(),
                "APPROVAL_APPROVED",
                "ACTIVITY_APPLICATION",
                application.getId(),
                Map.of("taskStatus", ApprovalStatus.PENDING.name()),
                Map.of("taskStatus", ApprovalStatus.APPROVED.name()),
                Map.of("resourceKey", task.getResourceKey(), "taskId", task.getId().toString())
        );
        taskRepository.flush();
        boolean allApproved = taskRepository
                .findByApplicationIdAndPayloadVersionOrderByCreatedAtAsc(
                        application.getId(),
                        task.getPayloadVersion()
                )
                .stream()
                .allMatch(item -> item.getStatus() == ApprovalStatus.APPROVED);
        if (allApproved) {
            confirm(application, actor.id());
            applicationRepository.flush();
            if (application.getStatus() == ApplicationStatus.CONFLICT_PENDING) {
                notificationOutboxService.publish(application.getId(), "APPLICATION_CONFLICT_PENDING",
                        application.getOwnerId(), "预约冲突待处理", "“" + application.getTitle() + "”未确认："
                                + application.getConflictReason() + "。请调整后重新提交。");
                return view(application);
            }
            if (!application.getOnsiteId().equals(application.getOwnerId())) {
                notificationOutboxService.publish(application.getId(), "ONSITE_ASSIGNED", application.getOnsiteId(),
                        "现场负责人安排", "请在现场执行中查看“" + application.getTitle() + "”的签到与交接安排。");
            }
            notificationOutboxService.publish(
                    application.getId(),
                    "APPLICATION_CONFIRMED",
                    application.getOwnerId(),
                    "活动已确认",
                    "“" + application.getTitle() + "”已完成全部审批，资源预约正式生效。"
            );
        } else {
            notificationOutboxService.publish(
                    application.getId(),
                    "APPROVAL_ITEM_APPROVED",
                    application.getOwnerId(),
                    "单项审批已通过",
                    "“" + application.getTitle() + "”的"
                            + switch (task.getRequiredRole()) {
                                case ACTIVITY_REVIEWER -> "活动指导审核";
                                case SAFETY_REVIEWER -> "安全保障审核";
                                default -> resourceDisplayName(task.getResourceKey());
                            } + "已通过。"
            );
        }
        return view(application);
    }

    @Transactional
    public ActivityDtos.ApplicationView cancel(String actorId, UUID applicationId) {
        ActivityApplicationEntity application = lockApplication(applicationId);
        requireOwner(actorId, application);
        if (application.getStatus() == ApplicationStatus.COMPLETED
                || application.getStatus() == ApplicationStatus.IN_PROGRESS
                || application.getStatus() == ApplicationStatus.CANCELLED
                || application.getStatus() == ApplicationStatus.REJECTED) {
            throw failure("INVALID_STATUS", "当前状态不能取消");
        }
        if (application.getStatus() == ApplicationStatus.CONFIRMED
                && LocalDateTime.now().isAfter(
                        application.getStartsAt().minusMinutes(
                                bookingRuleService.ruleForApplication(applicationId)
                                        .cancelDeadlineMinutes()
                        )
                )) {
            throw failure("CANCEL_DEADLINE_PASSED", "已超过活动开始前的取消截止时间");
        }
        cancelOpenTasks(applicationId, actorId, "活动申请已取消");
        jdbcTemplate.update(
                """
                UPDATE activity_change_request
                SET status = 'FAILED',
                    reason = '活动申请已取消',
                    decided_at = CURRENT_TIMESTAMP
                WHERE application_id = ?
                  AND status IN ('PENDING', 'NEEDS_CHANGE')
                """,
                applicationId
        );
        List<ResourceAllocationEntity> releasedAllocations = releaseCommitment(applicationId);
        ApplicationStatus previousStatus = application.getStatus();
        application.setStatus(ApplicationStatus.CANCELLED);
        auditService.recordStatusChange(
                applicationId,
                previousStatus,
                ApplicationStatus.CANCELLED,
                actorId,
                "活动负责人取消申请"
        );
        auditService.recordOperation(
                actorId,
                "APPLICATION_CANCELLED",
                "ACTIVITY_APPLICATION",
                applicationId,
                Map.of("status", previousStatus.name()),
                Map.of("status", ApplicationStatus.CANCELLED.name()),
                Map.of("title", application.getTitle())
        );
        notificationOutboxService.publish(
                applicationId,
                "APPLICATION_CANCELLED",
                application.getOwnerId(),
                "活动申请已取消",
                "“" + application.getTitle() + "”已取消，所占资源已经释放。"
        );
        waitlistService.matchReleasedAllocations(releasedAllocations);
        return view(application);
    }

    @Transactional(readOnly = true)
    public List<ActivityDtos.ApplicationView> mine(String actorId) {
        CampusUser actor = requireUser(actorId);
        List<ActivityApplicationEntity> applications = actor.hasRole(ActorRole.SYSTEM_ADMIN)
                ? applicationRepository.findAllByOrderByCreatedAtDesc()
                : applicationRepository.findByOwnerIdOrderByCreatedAtDesc(actorId);
        Map<String, String> ownerNames = new HashMap<>();
        return applications.stream()
                .map(application -> view(application, ownerNames))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ActivityDtos.TaskView> inbox(String actorId) {
        CampusUser actor = requireUser(actorId);
        List<ApprovalTaskEntity> tasks = actor.hasRole(ActorRole.SYSTEM_ADMIN)
                ? taskRepository.findByStatusOrderByCreatedAtAsc(ApprovalStatus.PENDING)
                : actor.roles().stream()
                        .flatMap(role -> taskRepository
                                .findByRequiredRoleAndStatusOrderByCreatedAtAsc(
                                        role,
                                        ApprovalStatus.PENDING
                                )
                                .stream())
                        .distinct()
                        .toList();
        Map<UUID, ActivityApplicationEntity> applications = applicationRepository
                .findAllById(tasks.stream()
                        .map(ApprovalTaskEntity::getApplicationId)
                        .distinct()
                        .toList())
                .stream()
                .collect(Collectors.toMap(
                        ActivityApplicationEntity::getId,
                        Function.identity()
                ));
        Map<String, String> ownerNames = new HashMap<>();
        return tasks.stream()
                .filter(task -> canReview(actor, task))
                .filter(task -> applications.containsKey(task.getApplicationId()))
                .filter(task -> applications.get(task.getApplicationId()).getStatus()
                        == ApplicationStatus.PENDING_APPROVAL)
                .map(task -> taskView(
                        task,
                        applications.get(task.getApplicationId()),
                        ownerNames
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ActivityDtos.ApplicationView> fieldActivities(String actorId) {
        CampusUser actor = requireUser(actorId);
        List<ApplicationStatus> visibleStatuses = List.of(
                ApplicationStatus.CONFIRMED,
                ApplicationStatus.IN_PROGRESS
        );
        List<ActivityApplicationEntity> activities;
        if (actor.hasRole(ActorRole.EQUIPMENT_ADMIN) || actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            activities = applicationRepository.findByStatusInOrderByStartsAtAsc(visibleStatuses);
        } else if (actor.hasRole(ActorRole.ACTIVITY_OWNER)) {
            activities = applicationRepository.findByOnsiteIdAndStatusInOrderByStartsAtAsc(
                    actor.id(),
                    visibleStatuses
            );
        } else {
            throw new BusinessException(
                    "ROLE_NOT_ALLOWED",
                    "当前角色不能查看现场执行台账",
                    HttpStatus.FORBIDDEN
            );
        }
        return activities
                .stream()
                .map(this::view)
                .toList();
    }

    private void confirm(ActivityApplicationEntity application, String actorId) {
        if (commitmentRepository.existsByApplicationIdAndStatus(
                application.getId(),
                CommitmentStatus.ACTIVE
        )) {
            application.setStatus(ApplicationStatus.CONFIRMED);
            auditService.recordStatusChange(
                    application.getId(),
                    ApplicationStatus.PENDING_APPROVAL,
                    ApplicationStatus.CONFIRMED,
                    actorId,
                    "全部审批通过"
            );
            return;
        }
        List<String> keys = application.getDemands().stream()
                .map(ResourceDemandEntity::getResourceKey)
                .sorted()
                .toList();
        List<com.activityreservation.commitment.ResourceLockEntity> locked = lockRepository.lockAll(keys);
        if (locked.size() != keys.size()) {
            throw failure("RESOURCE_LOCK_MISSING", "资源锁记录不完整，请检查校园资源初始化");
        }
        List<String> conflicts = availabilityService.conflicts(
                application,
                null,
                resourceKey -> bookingRuleService.ruleForApplicationResource(
                        application.getId(),
                        resourceKey
                )
        );
        application.setSourceEvidence(availabilityService.verifySources(application, conflicts));
        if (authRepository.findUser(application.getOwnerId()).isEmpty()) conflicts.add("活动发起人身份已失效");
        if (authRepository.findUser(application.getOnsiteId()).filter(user -> user.hasRole(ActorRole.ACTIVITY_OWNER)
                || user.hasRole(ActorRole.SYSTEM_ADMIN)).isEmpty()) conflicts.add("现场负责人身份已失效");
        if (!conflicts.isEmpty()) {
            application.setConflictReason(String.join("；", conflicts));
            application.setStatus(ApplicationStatus.CONFLICT_PENDING);
            auditService.recordStatusChange(
                    application.getId(),
                    ApplicationStatus.PENDING_APPROVAL,
                    ApplicationStatus.CONFLICT_PENDING,
                    actorId,
                    application.getConflictReason().substring(0, Math.min(1000, application.getConflictReason().length()))
            );
            auditService.recordOperation(
                    actorId,
                    "APPLICATION_CONFLICT_PENDING",
                    "ACTIVITY_APPLICATION",
                    application.getId(),
                    Map.of("status", ApplicationStatus.PENDING_APPROVAL.name()),
                    Map.of("status", ApplicationStatus.CONFLICT_PENDING.name()),
                    Map.of("conflictCount", conflicts.size(), "sources", application.getSourceEvidence())
            );
            return;
        }

        ResourceCommitmentEntity commitment = new ResourceCommitmentEntity(application.getId());
        application.getDemands().stream()
                .sorted(Comparator.comparing(ResourceDemandEntity::getResourceKey))
                .forEach(demand -> {
                    BookingRule rule = bookingRuleService.ruleForApplicationResource(
                            application.getId(),
                            demand.getResourceKey()
                    );
                    commitment.addAllocation(new ResourceAllocationEntity(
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
        commitmentRepository.save(commitment);
        application.setStatus(ApplicationStatus.CONFIRMED);
        auditService.recordStatusChange(
                application.getId(),
                ApplicationStatus.PENDING_APPROVAL,
                ApplicationStatus.CONFIRMED,
                actorId,
                "全部审批通过并完成最终资源校验"
        );
        auditService.recordOperation(
                actorId,
                "APPLICATION_CONFIRMED",
                "ACTIVITY_APPLICATION",
                application.getId(),
                Map.of("status", ApplicationStatus.PENDING_APPROVAL.name()),
                Map.of("status", ApplicationStatus.CONFIRMED.name()),
                Map.of("commitmentId", commitment.getId().toString())
        );
    }

    private List<ResourceAllocationEntity> releaseCommitment(UUID applicationId) {
        ResourceCommitmentEntity commitment = commitmentRepository
                .findByApplicationIdAndStatus(applicationId, CommitmentStatus.ACTIVE)
                .orElse(null);
        if (commitment == null) {
            return List.of();
        }
        List<ResourceAllocationEntity> allocations = List.copyOf(
                commitment.getAllocations()
        );
        commitment.release();
        return allocations;
    }

    private void cancelOpenTasks(UUID applicationId, String actorId, String reason) {
        List<ApprovalTaskEntity> openTasks = taskRepository
                .findByApplicationIdOrderByCreatedAtAsc(applicationId)
                .stream()
                .filter(task -> task.getStatus() == ApprovalStatus.PENDING)
                .toList();
        openTasks.forEach(task -> {
            task.decide(ApprovalStatus.CANCELLED, actorId, reason);
            auditService.recordApprovalDecided(task);
        });
        if (!openTasks.isEmpty()) {
            taskRepository.flush();
        }
    }

    private void cancelOtherOpenTasks(
            ApprovalTaskEntity currentTask,
            String actorId,
            String reason
    ) {
        taskRepository
                .findByApplicationIdAndPayloadVersionOrderByCreatedAtAsc(
                        currentTask.getApplicationId(),
                        currentTask.getPayloadVersion()
                )
                .stream()
                .filter(task -> !task.getId().equals(currentTask.getId()))
                .filter(task -> task.getStatus() == ApprovalStatus.PENDING)
                .forEach(task -> {
                    task.decide(ApprovalStatus.CANCELLED, actorId, reason);
                    auditService.recordApprovalDecided(task);
                });
    }

    private ActivityApplicationEntity lockApplication(UUID applicationId) {
        return applicationRepository.findByIdForUpdate(applicationId)
                .orElseThrow(() -> new BusinessException(
                        "APPLICATION_NOT_FOUND",
                        "活动申请不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private CampusUser requireUser(String actorId) {
        return authRepository.findUser(actorId)
                .orElseThrow(() -> new BusinessException(
                        "USER_NOT_FOUND",
                        "用户不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private void validateRequest(ActivityDtos.CreateRequest request) {
        if (!request.endsAt().isAfter(request.startsAt())) {
            throw failure("INVALID_TIME_RANGE", "结束时间必须晚于开始时间");
        }
        if (request.demands() == null || request.demands().isEmpty()) {
            throw failure("RESOURCE_REQUIRED", "至少需要一项资源需求");
        }
    }

    private void validateBookingWindow(ActivityDtos.CreateRequest request) {
        LocalDateTime earliest = null;
        LocalDateTime latest = null;
        for (ActivityDtos.DemandRequest demand : request.demands()) {
            String resourceKey = demand.resourceType().name() + ":" + demand.resourceCode();
            BookingRule rule = bookingRuleService.currentForResource(resourceKey);
            LocalDateTime resourceEarliest = LocalDateTime.now()
                    .plusMinutes(rule.minimumNoticeMinutes());
            LocalDateTime resourceLatest = LocalDateTime.now()
                    .plusDays(rule.maximumAdvanceDays());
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
    }

    private void validateBookingWindow(ActivityApplicationEntity application) {
        validateBookingWindow(new ActivityDtos.CreateRequest(
                application.getTitle(),
                application.getPurpose(),
                application.getParticipantCount(),
                application.getStartsAt(),
                application.getEndsAt(),
                application.getDemands().stream()
                        .map(demand -> new ActivityDtos.DemandRequest(
                                demand.getResourceType(),
                                demand.getResourceCode(),
                                demand.getQuantity()
                        ))
                        .toList()
        ));
    }

    private void requireRole(CampusUser actor, ActorRole role) {
        if (!actor.hasRole(role) && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException("ROLE_NOT_ALLOWED", "当前角色不能执行该操作", HttpStatus.FORBIDDEN);
        }
    }

    private void requireOwner(String actorId, ActivityApplicationEntity application) {
        CampusUser actor = requireUser(actorId);
        if (!application.getOwnerId().equals(actorId) && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException("NOT_APPLICATION_OWNER", "只有活动负责人可以执行该操作", HttpStatus.FORBIDDEN);
        }
    }

    private boolean canReview(CampusUser actor, ApprovalTaskEntity task) {
        return task.getRequiredRole() == ActorRole.ACTIVITY_REVIEWER
                || task.getRequiredRole() == ActorRole.SAFETY_REVIEWER || actor.canManage(task.getResourceKey());
    }

    private void requireApprover(
            CampusUser actor,
            ApprovalTaskEntity task,
            String applicationOwnerId
    ) {
        if (actor.id().equals(applicationOwnerId)) {
            throw new BusinessException(
                    "SELF_APPROVAL_DENIED",
                    "活动创建人不能审批自己的申请",
                    HttpStatus.FORBIDDEN
            );
        }
        if (!actor.hasRole(ActorRole.SYSTEM_ADMIN) && !actor.hasRole(task.getRequiredRole())) {
            throw new BusinessException("APPROVER_ROLE_MISMATCH", "当前角色不能处理该审批任务", HttpStatus.FORBIDDEN);
        }
        if (!canReview(actor, task)) {
            throw new BusinessException("RESOURCE_SCOPE_DENIED", "该资源不在当前用户的审批范围内", HttpStatus.FORBIDDEN);
        }
    }

    private void requireReason(String reason) {
        if (reason == null || reason.isBlank()) {
            throw failure("REASON_REQUIRED", "驳回或要求补正时必须填写原因");
        }
    }

    private BusinessException failure(String code, String message) {
        return new BusinessException(code, message, HttpStatus.CONFLICT);
    }

    private ActivityDtos.ApplicationView view(ActivityApplicationEntity application) {
        return view(application, new HashMap<>());
    }

    private ActivityDtos.ApplicationView view(
            ActivityApplicationEntity application,
            Map<String, String> ownerNames
    ) {
        List<ActivityDtos.DemandView> demands = application.getDemands().stream()
                .map(item -> new ActivityDtos.DemandView(
                        item.getId(),
                        item.getResourceType(),
                        item.getResourceCode(),
                        item.getResourceKey(),
                        item.getQuantity(),
                        item.getStartsAt(),
                        item.getEndsAt()
                ))
                .toList();
        List<ActivityDtos.TaskView> tasks = taskRepository
                .findByApplicationIdOrderByCreatedAtAsc(application.getId())
                .stream()
                .map(task -> taskView(task, application, ownerNames))
                .toList();
        String ownerName = ownerName(application.getOwnerId(), ownerNames);
        UUID commitmentId = commitmentRepository
                .findByApplicationIdAndStatus(application.getId(), CommitmentStatus.ACTIVE)
                .map(ResourceCommitmentEntity::getId)
                .orElse(null);
        return new ActivityDtos.ApplicationView(
                application.getId(),
                application.getOwnerId(),
                ownerName,
                application.getTitle(),
                application.getPurpose(),
                application.getParticipantCount(),
                application.getStartsAt(),
                application.getEndsAt(),
                application.getStatus(),
                application.getEntityVersion(),
                application.getCreatedAt(),
                demands,
                tasks,
                commitmentId, application.scenario(), application.getOrganizingUnit(),
                ownerName(application.getOnsiteId(), ownerNames), application.getConflictReason(),
                application.getSourceEvidence()
        );
    }

    private ActivityDtos.TaskView taskView(
            ApprovalTaskEntity task,
            ActivityApplicationEntity application,
            Map<String, String> ownerNames
    ) {
        int requestedQuantity = application.getDemands().stream()
                .filter(demand -> demand.getResourceKey().equals(task.getResourceKey()))
                .findFirst()
                .map(ResourceDemandEntity::getQuantity)
                .orElse(1);
        boolean availabilityOk = true;
        int availableQuantity = 0;
        String availabilityMessage = "审批任务已处理";
        if (task.getStatus() == ApprovalStatus.PENDING) {
            var rule = bookingRuleService.ruleForApplicationResource(application.getId(), task.getResourceKey());
            var start = application.getStartsAt().minusMinutes(rule.setupBufferMinutes());
            var end = application.getEndsAt().plusMinutes(rule.cleanupBufferMinutes());
            if (task.getResourceType() == ResourceType.VENUE) {
                CampusVenue venue = campusGateway.requireVenue(
                        task.getResourceKey().substring(task.getResourceKey().indexOf(':') + 1)
                );
                boolean insideOpeningHours = withinVenueOpeningHours(
                        venue,
                        start, end
                );
                boolean unoccupied = availabilityService.venueAvailable(
                        venue.code(),
                        start, end
                );
                availabilityOk = insideOpeningHours && unoccupied && venue.capacity() >= application.getParticipantCount()
                        && resourceCatalogService.isActive(task.getResourceKey());
                availableQuantity = availabilityOk ? 1 : 0;
                availabilityMessage = !insideOpeningHours
                        ? "非开放时段"
                        : !unoccupied ? "已被占用或排课" : !availabilityOk ? "容量不足或已停用" : "可用";
            } else {
                String equipmentCode = task.getResourceKey()
                        .substring(task.getResourceKey().indexOf(':') + 1);
                availableQuantity = availabilityService.availableQuantity(
                        equipmentCode,
                        start, end
                );
                availabilityOk = availableQuantity >= requestedQuantity;
                availabilityMessage = availabilityOk
                        ? "库存充足，可用 " + availableQuantity + " 件"
                        : "库存不足，可用 " + availableQuantity
                                + " 件，需 " + requestedQuantity + " 件";
            }
        }
        return new ActivityDtos.TaskView(
                task.getId(),
                task.getApplicationId(),
                application.getTitle(),
                application.getOwnerId(),
                ownerName(application.getOwnerId(), ownerNames),
                application.getStartsAt(),
                application.getEndsAt(),
                task.getResourceKey(),
                task.getResourceType(),
                requestedQuantity,
                availabilityOk,
                availableQuantity,
                availabilityMessage,
                task.getRequiredRole().name(),
                task.getStatus(),
                task.getDecidedBy(),
                task.getReason(),
                task.getCreatedAt(),
                task.getDecidedAt(), task.getBasis(), application.scenario(), application.getOrganizingUnit(),
                application.getPurpose(), application.getParticipantCount()
        );
    }

    private String ownerName(String ownerId, Map<String, String> ownerNames) {
        return ownerNames.computeIfAbsent(
                ownerId,
                id -> authRepository.findUser(id)
                        .map(CampusUser::name)
                        .orElse(id)
        );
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

    private String resourceDisplayName(String resourceKey) {
        String code = resourceKey.substring(resourceKey.indexOf(':') + 1);
        return resourceKey.startsWith("VENUE:")
                ? campusGateway.requireVenue(code).name()
                : campusGateway.requireEquipment(code).name();
    }
}
