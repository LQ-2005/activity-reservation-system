package com.activityreservation.operations;

import com.activityreservation.activity.ActivityApplicationEntity;
import com.activityreservation.activity.ActivityApplicationRepository;
import com.activityreservation.activity.ResourceDemandEntity;
import com.activityreservation.audit.AuditService;
import com.activityreservation.auth.AuthRepository;
import com.activityreservation.booking.BookingRule;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.campus.CampusGateway;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.ResourceType;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class FieldOperationsService {

    private final ActivityApplicationRepository applicationRepository;
    private final AuthRepository authRepository;
    private final CampusGateway campusGateway;
    private final JdbcTemplate jdbcTemplate;
    private final AuditService auditService;
    private final BookingRuleService bookingRuleService;
    private final Clock clock;

    public FieldOperationsService(
            ActivityApplicationRepository applicationRepository,
            AuthRepository authRepository,
            CampusGateway campusGateway,
            JdbcTemplate jdbcTemplate,
            AuditService auditService,
            BookingRuleService bookingRuleService,
            Clock clock
    ) {
        this.applicationRepository = applicationRepository;
        this.authRepository = authRepository;
        this.campusGateway = campusGateway;
        this.jdbcTemplate = jdbcTemplate;
        this.auditService = auditService;
        this.bookingRuleService = bookingRuleService;
        this.clock = clock;
    }

    @Transactional
    public FieldOperationsDtos.FieldActivityView detail(String actorId, UUID applicationId) {
        CampusUser actor = requireUser(actorId);
        ActivityApplicationEntity application = requireApplication(applicationId);
        requireFieldAccess(actor, application);
        markOverdue(applicationId);
        return buildView(actor, application);
    }

    @Transactional
    public FieldOperationsDtos.FieldActivityView checkIn(
            String actorId,
            UUID applicationId,
            FieldOperationsDtos.CheckInRequest request
    ) {
        CampusUser actor = requireUser(actorId);
        ActivityApplicationEntity application = lockApplication(applicationId);
        requireFieldAccess(actor, application);
        if (!isOnsite(actor, application) && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw failure("CHECK_IN_FORBIDDEN", "只有活动负责人可以签到", HttpStatus.FORBIDDEN);
        }
        if (application.getStatus() != ApplicationStatus.CONFIRMED) {
            throw failure("INVALID_STATUS", "只有已确认活动可以签到");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        BookingRule rule = bookingRuleService.ruleForApplication(applicationId);
        LocalDateTime opensAt = application.getStartsAt()
                .minusMinutes(rule.checkInOpenMinutesBefore());
        LocalDateTime closesAt = application.getStartsAt()
                .plusMinutes(rule.checkInCloseMinutesAfter());
        if (now.isBefore(opensAt) || now.isAfter(closesAt)) {
            throw failure("OUTSIDE_CHECK_IN_WINDOW", "当前不在活动签到窗口内");
        }
        String venueKey = application.getDemands().stream()
                .filter(item -> item.getResourceType() == ResourceType.VENUE)
                .findFirst()
                .map(ResourceDemandEntity::getResourceKey)
                .orElseThrow(() -> failure("VENUE_REQUIRED", "活动没有关联场地"));
        String venueCode = venueKey.substring(venueKey.indexOf(':') + 1);
        if (!campusGateway.canOpenDoor(actorId, venueCode)) {
            throw failure("DOOR_ACCESS_DENIED", "当前账号未获得该场地的进入权限");
        }
        Integer attendeeCount = request == null || request.attendeeCount() == null
                ? application.getParticipantCount()
                : request.attendeeCount();
        if (attendeeCount < 0) {
            throw failure("INVALID_ATTENDEE_COUNT", "实际到场人数不能小于 0", HttpStatus.BAD_REQUEST);
        }
        jdbcTemplate.update(
                """
                INSERT INTO check_in_record (
                    id, application_id, venue_resource_key, checked_in_by,
                    attendee_count, door_access_granted, notes
                ) VALUES (?, ?, ?, ?, ?, TRUE, ?)
                """,
                UUID.randomUUID(),
                applicationId,
                venueKey,
                actorId,
                attendeeCount,
                trimToNull(request == null ? null : request.notes())
        );
        application.setStatus(ApplicationStatus.IN_PROGRESS);
        auditService.recordStatusChange(
                applicationId,
                ApplicationStatus.CONFIRMED,
                ApplicationStatus.IN_PROGRESS,
                actorId,
                "活动负责人完成签到"
        );
        auditService.recordOperation(
                actorId,
                "ACTIVITY_CHECKED_IN",
                "ACTIVITY_APPLICATION",
                applicationId,
                Map.of("status", ApplicationStatus.CONFIRMED.name()),
                Map.of("status", ApplicationStatus.IN_PROGRESS.name()),
                Map.of("attendeeCount", attendeeCount)
        );
        return buildView(actor, application);
    }

    @Transactional
    public FieldOperationsDtos.FieldActivityView checkout(
            String actorId,
            UUID applicationId,
            FieldOperationsDtos.CheckoutRequest request
    ) {
        CampusUser actor = requireUser(actorId);
        ActivityApplicationEntity application = lockApplication(applicationId);
        requireEquipmentOperator(actor);
        if (application.getStatus() != ApplicationStatus.IN_PROGRESS) {
            throw failure("INVALID_STATUS", "活动签到后才能借出设备");
        }
        if (!hasCheckedIn(applicationId)) {
            throw failure("CHECK_IN_REQUIRED", "请先完成活动签到");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime dueAt = dueAt(application);
        if (!dueAt.isAfter(now)) {
            throw failure("INVALID_DUE_TIME", "应归还时间必须晚于当前时间", HttpStatus.BAD_REQUEST);
        }
        List<UUID> assetIds = new ArrayList<>(new LinkedHashSet<>(request.assetIds()));
        Map<String, Requirement> requirements = equipmentRequirements(application);
        Map<String, Long> recordedCounts = loadLoans(applicationId).stream()
                .filter(loan -> !"CANCELLED".equals(loan.status()))
                .collect(Collectors.groupingBy(
                        FieldOperationsDtos.LoanView::equipmentKey,
                        Collectors.counting()
                ));
        Map<String, Long> newCounts = new java.util.HashMap<>();
        List<AssetRow> selectedAssets = new ArrayList<>();

        for (UUID assetId : assetIds) {
            AssetRow asset = lockAsset(assetId);
            Requirement requirement = requirements.get(asset.equipmentKey());
            if (requirement == null) {
                throw failure("ASSET_NOT_REQUESTED", "设备 " + asset.assetCode() + " 不属于本活动申请");
            }
            if (!actor.canManage(asset.equipmentKey())) {
                throw new BusinessException(
                        "RESOURCE_SCOPE_DENIED",
                        "该设备不在当前账号的管理范围内",
                        HttpStatus.FORBIDDEN
                );
            }
            if (!"AVAILABLE".equals(asset.state())) {
                throw failure(
                        "ASSET_NOT_AVAILABLE",
                        "设备 " + asset.assetCode() + " 当前状态为 " + assetStateLabel(asset.state())
                );
            }
            long alreadyRecorded = recordedCounts.getOrDefault(asset.equipmentKey(), 0L);
            long selectedForType = newCounts.getOrDefault(asset.equipmentKey(), 0L);
            if (alreadyRecorded + selectedForType + 1 > requirement.quantity()) {
                throw failure(
                        "LOAN_QUANTITY_EXCEEDED",
                        requirement.name() + " 申请 " + requirement.quantity()
                                + " 件，不能多借"
                );
            }
            newCounts.merge(asset.equipmentKey(), 1L, Long::sum);
            selectedAssets.add(asset);
        }

        String incompleteEquipment = requirements.values().stream()
                .filter(requirement -> recordedCounts.getOrDefault(requirement.resourceKey(), 0L)
                        + newCounts.getOrDefault(requirement.resourceKey(), 0L)
                        < requirement.quantity())
                .map(requirement -> requirement.name())
                .collect(Collectors.joining("、"));
        if (!incompleteEquipment.isBlank()) {
            throw failure(
                    "CHECKOUT_INCOMPLETE",
                    "请按申请数量完成全部设备选择：" + incompleteEquipment
            );
        }

        for (AssetRow asset : selectedAssets) {
            UUID allocationId = jdbcTemplate.query(
                    """
                    SELECT ra.id
                    FROM resource_allocations ra
                    JOIN resource_commitments rc ON rc.id = ra.commitment_id
                    WHERE rc.application_id = ?
                      AND rc.status = 'ACTIVE'
                      AND ra.resource_key = ?
                    LIMIT 1
                    """,
                    (resultSet, rowNumber) -> resultSet.getObject("id", UUID.class),
                    applicationId,
                    asset.equipmentKey()
            ).stream().findFirst().orElse(null);

            jdbcTemplate.update(
                    """
                    INSERT INTO equipment_loan (
                        id, application_id, allocation_id, asset_id, equipment_key,
                        borrower_id, checked_out_by, checked_out_at, due_at, status, notes
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, ?, 'CHECKED_OUT', ?)
                    """,
                    UUID.randomUUID(),
                    applicationId,
                    allocationId,
                    asset.id(),
                    asset.equipmentKey(),
                    application.getOnsiteId(),
                    actorId,
                    dueAt,
                    trimToNull(request.notes())
            );
            jdbcTemplate.update(
                """
                UPDATE equipment_asset
                SET state = 'LOANED',
                    current_location = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                    application.getTitle(),
                    asset.id()
            );
        }
        auditService.recordOperation(
                actorId,
                "EQUIPMENT_CHECKED_OUT",
                "ACTIVITY_APPLICATION",
                applicationId,
                null,
                Map.of(
                        "assetCount", selectedAssets.size(),
                        "assetIds", selectedAssets.stream().map(asset -> asset.id().toString()).toList()
                ),
                Map.of("dueAt", dueAt.toString())
        );
        return buildView(actor, application);
    }

    @Transactional
    public FieldOperationsDtos.ReturnResult returnLoan(
            String actorId,
            UUID loanId,
            FieldOperationsDtos.ReturnRequest request
    ) {
        CampusUser actor = requireUser(actorId);
        requireEquipmentOperator(actor);
        markAllOverdue();
        LoanRow loan = jdbcTemplate.query(
                        """
                        SELECT l.*, a.asset_code, rc.name AS equipment_name
                        FROM equipment_loan l
                        JOIN equipment_asset a ON a.id = l.asset_id
                        JOIN resource_catalog rc ON rc.resource_key = l.equipment_key
                        WHERE l.id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> loanRow(resultSet),
                        loanId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "LOAN_NOT_FOUND",
                        "设备借出记录不存在",
                        HttpStatus.NOT_FOUND
                ));
        if (!actor.canManage(loan.equipmentKey())) {
            throw new BusinessException(
                    "RESOURCE_SCOPE_DENIED",
                    "该设备不在当前账号的管理范围内",
                    HttpStatus.FORBIDDEN
            );
        }
        if (!isOpen(loan.status())) {
            throw failure("LOAN_ALREADY_RETURNED", "该设备已经完成归还");
        }

        boolean accepted = request.condition() == FieldOperationsDtos.ReturnCondition.GOOD;
        String loanStatus = accepted ? "RETURNED" : "EXCEPTION";
        String assetState = switch (request.condition()) {
            case GOOD -> "AVAILABLE";
            case DAMAGED -> "BROKEN";
            case MISSING -> "MISSING";
            case INCOMPLETE -> "MAINTENANCE";
        };
        jdbcTemplate.update(
                """
                INSERT INTO equipment_return (
                    id, loan_id, received_by, condition_status,
                    issue_description, accepted, asset_state_after
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                UUID.randomUUID(),
                loan.id(),
                actorId,
                request.condition().name(),
                trimToNull(request.issueDescription()),
                accepted,
                assetState
        );
        jdbcTemplate.update(
                """
                UPDATE equipment_loan
                SET status = ?, entity_version = entity_version + 1
                WHERE id = ?
                """,
                loanStatus,
                loan.id()
        );
        jdbcTemplate.update(
                """
                UPDATE equipment_asset
                SET state = ?,
                    current_location = '设备仓库',
                    updated_at = CURRENT_TIMESTAMP,
                    entity_version = entity_version + 1
                WHERE id = ?
                """,
                assetState,
                loan.assetId()
        );
        auditService.recordOperation(
                actorId,
                "EQUIPMENT_RETURNED",
                "EQUIPMENT_LOAN",
                loan.id(),
                Map.of("status", loan.status()),
                Map.of("status", loanStatus, "assetState", assetState),
                Map.of(
                        "applicationId", loan.applicationId().toString(),
                        "condition", request.condition().name()
                )
        );

        ActivityApplicationEntity application = lockApplication(loan.applicationId());
        List<FieldOperationsDtos.LoanView> currentLoans = loadLoans(application.getId());
        boolean hasOpenLoan = currentLoans.stream().anyMatch(item -> isOpen(item.status()));
        if (!hasOpenLoan && equipmentFullyRecorded(application, currentLoans)) {
            application.setStatus(ApplicationStatus.COMPLETED);
            auditService.recordStatusChange(
                    application.getId(),
                    ApplicationStatus.IN_PROGRESS,
                    ApplicationStatus.COMPLETED,
                    actorId,
                    "设备借还记录全部结清"
            );
            auditService.recordOperation(
                    actorId,
                    "ACTIVITY_COMPLETED",
                    "ACTIVITY_APPLICATION",
                    application.getId(),
                    Map.of("status", ApplicationStatus.IN_PROGRESS.name()),
                    Map.of("status", ApplicationStatus.COMPLETED.name()),
                    Map.of("loanCount", currentLoans.size())
            );
        }
        FieldOperationsDtos.FieldActivityView view = buildView(actor, application, currentLoans);
        return new FieldOperationsDtos.ReturnResult(
                view,
                affectedReservationsForLoans(application.getId(), currentLoans)
        );
    }

    @Transactional
    public FieldOperationsDtos.FieldActivityView complete(String actorId, UUID applicationId) {
        CampusUser actor = requireUser(actorId);
        ActivityApplicationEntity application = lockApplication(applicationId);
        requireFieldAccess(actor, application);
        if (!isOnsite(actor, application)
                && !actor.hasRole(ActorRole.EQUIPMENT_ADMIN)
                && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "COMPLETE_FORBIDDEN",
                    "当前账号不能完成该活动",
                    HttpStatus.FORBIDDEN
            );
        }
        if (application.getStatus() != ApplicationStatus.IN_PROGRESS) {
            throw failure("INVALID_STATUS", "只有执行中的活动可以完成");
        }
        markOverdue(applicationId);
        List<FieldOperationsDtos.LoanView> loans = loadLoans(applicationId);
        if (loans.stream().anyMatch(item -> isOpen(item.status()))) {
            throw failure("EQUIPMENT_NOT_RETURNED", "仍有设备尚未归还，不能完成活动");
        }
        if (!equipmentFullyRecorded(application, loans)) {
            throw failure("EQUIPMENT_NOT_CHECKED_OUT", "申请的设备尚未全部登记借出，不能完成活动");
        }
        application.setStatus(ApplicationStatus.COMPLETED);
        auditService.recordStatusChange(
                applicationId,
                ApplicationStatus.IN_PROGRESS,
                ApplicationStatus.COMPLETED,
                actorId,
                "现场执行完成"
        );
        auditService.recordOperation(
                actorId,
                "ACTIVITY_COMPLETED",
                "ACTIVITY_APPLICATION",
                applicationId,
                Map.of("status", ApplicationStatus.IN_PROGRESS.name()),
                Map.of("status", ApplicationStatus.COMPLETED.name()),
                Map.of("loanCount", loans.size())
        );
        return buildView(actor, application, loans);
    }

    private FieldOperationsDtos.FieldActivityView buildView(
            CampusUser actor,
            ActivityApplicationEntity application
    ) {
        return buildView(actor, application, loadLoans(application.getId()));
    }

    private FieldOperationsDtos.FieldActivityView buildView(
            CampusUser actor,
            ActivityApplicationEntity application,
            List<FieldOperationsDtos.LoanView> loans
    ) {
        CampusUser owner = authRepository.findUser(application.getOwnerId()).orElse(actor);
        FieldOperationsDtos.CheckInView checkIn = loadCheckIn(application.getId());
        List<FieldOperationsDtos.EquipmentGroupView> equipment = equipmentRequirements(application)
                .values()
                .stream()
                .map(requirement -> {
                    long open = loans.stream()
                            .filter(loan -> loan.equipmentKey().equals(requirement.resourceKey()))
                            .filter(loan -> isOpen(loan.status()))
                            .count();
                    long returned = loans.stream()
                            .filter(loan -> loan.equipmentKey().equals(requirement.resourceKey()))
                            .filter(loan -> !isOpen(loan.status()) && !"CANCELLED".equals(loan.status()))
                            .count();
                    return new FieldOperationsDtos.EquipmentGroupView(
                            requirement.resourceKey(),
                            requirement.code(),
                            requirement.name(),
                            requirement.quantity(),
                            Math.toIntExact(open),
                            Math.toIntExact(returned),
                            loadAssets(requirement.resourceKey())
                    );
                })
                .toList();
        boolean openLoans = loans.stream().anyMatch(loan -> isOpen(loan.status()));
        boolean fullyRecorded = equipmentFullyRecorded(application, loans);
        LocalDateTime now = LocalDateTime.now(clock);
        BookingRule rule = bookingRuleService.ruleForApplication(application.getId());
        boolean insideCheckInWindow = !now.isBefore(
                application.getStartsAt().minusMinutes(rule.checkInOpenMinutesBefore())
        ) && !now.isAfter(
                application.getStartsAt().plusMinutes(rule.checkInCloseMinutesAfter())
        );
        boolean canCheckIn = application.getStatus() == ApplicationStatus.CONFIRMED
                && insideCheckInWindow
                && (isOnsite(actor, application) || actor.hasRole(ActorRole.SYSTEM_ADMIN));
        boolean canCheckOut = application.getStatus() == ApplicationStatus.IN_PROGRESS
                && checkIn != null
                && (actor.hasRole(ActorRole.EQUIPMENT_ADMIN) || actor.hasRole(ActorRole.SYSTEM_ADMIN));
        boolean canComplete = application.getStatus() == ApplicationStatus.IN_PROGRESS
                && !openLoans
                && fullyRecorded
                && (isOnsite(actor, application)
                        || actor.hasRole(ActorRole.EQUIPMENT_ADMIN)
                        || actor.hasRole(ActorRole.SYSTEM_ADMIN));
        String completionHint;
        if (application.getStatus() != ApplicationStatus.IN_PROGRESS) {
            completionHint = application.getStatus() == ApplicationStatus.CONFIRMED
                    && !insideCheckInWindow
                    ? "签到窗口为活动开始前 " + rule.checkInOpenMinutesBefore() + " 分钟至开始后 " + rule.checkInCloseMinutesAfter() + " 分钟"
                    : "签到、借出设备并完成归还验收后可以结束活动";
        } else if (openLoans) {
            completionHint = "仍有设备处于借出或逾期状态";
        } else if (!fullyRecorded) {
            completionHint = "申请的设备尚未全部登记借出";
        } else {
            completionHint = "设备借还记录已全部结清";
        }
        return new FieldOperationsDtos.FieldActivityView(
                new FieldOperationsDtos.FieldApplicationView(
                        application.getId(),
                        application.getOwnerId(),
                        owner.name(),
                        application.getTitle(),
                        application.getPurpose(),
                        application.getParticipantCount(),
                        application.getStartsAt(),
                        application.getEndsAt(),
                        application.getStatus(),
                        application.getEntityVersion()
                ),
                checkIn,
                equipment,
                loans,
                affectedReservationsForLoans(application.getId(), loans),
                canCheckIn,
                canCheckOut,
                canComplete,
                completionHint, dueAt(application), requireUser(application.getOnsiteId()).name()
        );
    }

    private FieldOperationsDtos.CheckInView loadCheckIn(UUID applicationId) {
        return jdbcTemplate.query(
                        """
                        SELECT c.checked_in_at, c.attendee_count,
                               c.door_access_granted, c.notes,
                               COALESCE(p.display_name, c.checked_in_by) AS checked_in_by_name
                        FROM check_in_record c
                        LEFT JOIN campus_user_projection p ON p.user_id = c.checked_in_by
                        WHERE c.application_id = ?
                        """,
                        (resultSet, rowNumber) -> new FieldOperationsDtos.CheckInView(
                                toInstant(resultSet, "checked_in_at"),
                                resultSet.getString("checked_in_by_name"),
                                resultSet.getObject("attendee_count", Integer.class),
                                resultSet.getBoolean("door_access_granted"),
                                resultSet.getString("notes")
                        ),
                        applicationId
                )
                .stream()
                .findFirst()
                .orElse(null);
    }

    private List<FieldOperationsDtos.LoanView> loadLoans(UUID applicationId) {
        return jdbcTemplate.query(
                """
                SELECT l.id, l.asset_id, l.equipment_key, l.borrower_id,
                       l.checked_out_by, l.checked_out_at, l.due_at, l.status, l.notes,
                       a.asset_code, rc.name AS equipment_name,
                       COALESCE(bp.display_name, l.borrower_id) AS borrower_name,
                       COALESCE(cp.display_name, l.checked_out_by) AS checked_out_by_name,
                       r.returned_at, r.condition_status, r.accepted, r.issue_description
                FROM equipment_loan l
                JOIN equipment_asset a ON a.id = l.asset_id
                JOIN resource_catalog rc ON rc.resource_key = l.equipment_key
                LEFT JOIN campus_user_projection bp ON bp.user_id = l.borrower_id
                LEFT JOIN campus_user_projection cp ON cp.user_id = l.checked_out_by
                LEFT JOIN equipment_return r ON r.loan_id = l.id
                WHERE l.application_id = ?
                ORDER BY l.checked_out_at DESC, a.asset_code
                """,
                (resultSet, rowNumber) -> new FieldOperationsDtos.LoanView(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("asset_id", UUID.class),
                        resultSet.getString("asset_code"),
                        resultSet.getString("equipment_key"),
                        resultSet.getString("equipment_name"),
                        resultSet.getString("borrower_name"),
                        resultSet.getString("checked_out_by_name"),
                        toInstant(resultSet, "checked_out_at"),
                        toInstant(resultSet, "due_at"),
                        resultSet.getString("status"),
                        resultSet.getString("notes"),
                        toInstant(resultSet, "returned_at"),
                        resultSet.getString("condition_status"),
                        resultSet.getObject("accepted", Boolean.class),
                        resultSet.getString("issue_description")
                ),
                applicationId
        );
    }

    private List<FieldOperationsDtos.AssetView> loadAssets(String equipmentKey) {
        return jdbcTemplate.query(
                """
                SELECT a.id, a.equipment_key, rc.name AS equipment_name,
                       a.asset_code, a.serial_number, a.state,
                       a.current_location, a.notes
                FROM equipment_asset a
                JOIN resource_catalog rc ON rc.resource_key = a.equipment_key
                WHERE a.equipment_key = ?
                ORDER BY
                    CASE a.state
                        WHEN 'AVAILABLE' THEN 0
                        WHEN 'LOANED' THEN 1
                        ELSE 2
                    END,
                    a.asset_code
                """,
                (resultSet, rowNumber) -> new FieldOperationsDtos.AssetView(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("equipment_key"),
                        resultSet.getString("equipment_name"),
                        resultSet.getString("asset_code"),
                        resultSet.getString("serial_number"),
                        resultSet.getString("state"),
                        resultSet.getString("current_location"),
                        resultSet.getString("notes")
                ),
                equipmentKey
        );
    }

    private List<FieldOperationsDtos.AffectedReservationView> affectedReservationsForLoans(
            UUID applicationId,
            List<FieldOperationsDtos.LoanView> loans
    ) {
        Set<String> affectedKeys = loans.stream()
                .filter(loan -> "OVERDUE".equals(loan.status())
                        || (loan.returnCondition() != null && !"GOOD".equals(loan.returnCondition())))
                .map(FieldOperationsDtos.LoanView::equipmentKey)
                .collect(Collectors.toSet());
        List<FieldOperationsDtos.AffectedReservationView> result = new ArrayList<>();
        for (String resourceKey : affectedKeys) {
            result.addAll(jdbcTemplate.query(
                    """
                    SELECT a.id, a.title, COALESCE(p.display_name, a.owner_id) AS owner_name,
                           ra.starts_at, ra.ends_at, ra.quantity
                    FROM resource_allocations ra
                    JOIN resource_commitments rc ON rc.id = ra.commitment_id
                    JOIN activity_applications a ON a.id = rc.application_id
                    LEFT JOIN campus_user_projection p ON p.user_id = a.owner_id
                    WHERE ra.resource_key = ?
                      AND rc.status = 'ACTIVE'
                      AND a.id <> ?
                      AND ra.ends_at > CURRENT_TIMESTAMP
                    ORDER BY ra.starts_at
                    LIMIT 30
                    """,
                    (resultSet, rowNumber) -> new FieldOperationsDtos.AffectedReservationView(
                            resultSet.getObject("id", UUID.class),
                            resultSet.getString("title"),
                            resultSet.getString("owner_name"),
                            resultSet.getObject("starts_at", LocalDateTime.class),
                            resultSet.getObject("ends_at", LocalDateTime.class),
                            resultSet.getInt("quantity")
                    ),
                    resourceKey,
                    applicationId
            ));
        }
        return result.stream()
                .collect(Collectors.toMap(
                        item -> item.applicationId() + ":" + item.startsAt() + ":" + item.quantity(),
                        Function.identity(),
                        (left, right) -> left
                ))
                .values()
                .stream()
                .sorted(java.util.Comparator.comparing(
                        FieldOperationsDtos.AffectedReservationView::startsAt
                ))
                .toList();
    }

    private Map<String, Requirement> equipmentRequirements(ActivityApplicationEntity application) {
        return application.getDemands().stream()
                .filter(demand -> demand.getResourceType() == ResourceType.EQUIPMENT)
                .collect(Collectors.toMap(
                        ResourceDemandEntity::getResourceKey,
                        demand -> new Requirement(
                                demand.getResourceKey(),
                                demand.getResourceCode(),
                                loadEquipmentName(demand.getResourceKey()),
                                demand.getQuantity()
                        ),
                        (left, right) -> left,
                        java.util.LinkedHashMap::new
                ));
    }

    private String loadEquipmentName(String resourceKey) {
        List<String> names = jdbcTemplate.query(
                "SELECT name FROM resource_catalog WHERE resource_key = ?",
                (resultSet, rowNumber) -> resultSet.getString("name"),
                resourceKey
        );
        return names.isEmpty() ? resourceKey : names.get(0);
    }

    private boolean equipmentFullyRecorded(
            ActivityApplicationEntity application,
            List<FieldOperationsDtos.LoanView> loans
    ) {
        Map<String, Long> recorded = loans.stream()
                .filter(loan -> !"CANCELLED".equals(loan.status()))
                .collect(Collectors.groupingBy(
                        FieldOperationsDtos.LoanView::equipmentKey,
                        Collectors.counting()
                ));
        return equipmentRequirements(application).values().stream()
                .allMatch(requirement -> recorded.getOrDefault(requirement.resourceKey(), 0L)
                        >= requirement.quantity());
    }

    private AssetRow lockAsset(UUID assetId) {
        return jdbcTemplate.query(
                        """
                        SELECT a.*, rc.resource_key, rc.name AS equipment_name
                        FROM equipment_asset a
                        JOIN resource_catalog rc ON rc.resource_key = a.equipment_key
                        WHERE a.id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> new AssetRow(
                                resultSet.getObject("id", UUID.class),
                                resultSet.getString("equipment_key"),
                                resultSet.getString("asset_code"),
                                resultSet.getString("state")
                        ),
                        assetId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "ASSET_NOT_FOUND",
                        "设备实物不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private LoanRow loanRow(ResultSet resultSet) throws SQLException {
        return new LoanRow(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("application_id", UUID.class),
                resultSet.getObject("asset_id", UUID.class),
                resultSet.getString("equipment_key"),
                resultSet.getString("asset_code"),
                resultSet.getString("equipment_name"),
                resultSet.getString("status")
        );
    }

    private void markOverdue(UUID applicationId) {
        jdbcTemplate.update(
                """
                UPDATE equipment_loan
                SET status = 'OVERDUE', entity_version = entity_version + 1
                WHERE application_id = ?
                  AND status = 'CHECKED_OUT'
                  AND due_at < CURRENT_TIMESTAMP
                """,
                applicationId
        );
    }

    private void markAllOverdue() {
        jdbcTemplate.update(
                """
                UPDATE equipment_loan
                SET status = 'OVERDUE', entity_version = entity_version + 1
                WHERE status = 'CHECKED_OUT'
                  AND due_at < CURRENT_TIMESTAMP
                """
        );
    }

    private boolean hasCheckedIn(UUID applicationId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM check_in_record WHERE application_id = ?",
                Integer.class,
                applicationId
        );
        return count != null && count > 0;
    }

    private ActivityApplicationEntity requireApplication(UUID applicationId) {
        return applicationRepository.findById(applicationId)
                .orElseThrow(() -> new BusinessException(
                        "APPLICATION_NOT_FOUND",
                        "活动申请不存在",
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

    private CampusUser requireUser(String actorId) {
        return authRepository.findUser(actorId)
                .orElseThrow(() -> new BusinessException(
                        "USER_NOT_FOUND",
                        "用户不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private void requireFieldAccess(CampusUser actor, ActivityApplicationEntity application) {
        if (!isOnsite(actor, application)
                && !actor.hasRole(ActorRole.EQUIPMENT_ADMIN)
                && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "FIELD_ACCESS_DENIED",
                    "当前账号不能查看该活动的现场执行信息",
                    HttpStatus.FORBIDDEN
            );
        }
    }

    private void requireEquipmentOperator(CampusUser actor) {
        if (!actor.hasRole(ActorRole.EQUIPMENT_ADMIN) && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "ROLE_NOT_ALLOWED",
                    "只有设备管理员可以执行设备借还操作",
                    HttpStatus.FORBIDDEN
            );
        }
    }

    // A single handover may contain several equipment types. The earliest deadline applies.
    private LocalDateTime dueAt(ActivityApplicationEntity application) {
        int minutes = application.getDemands().stream()
                .filter(d -> d.getResourceType() == ResourceType.EQUIPMENT)
                .mapToInt(d -> bookingRuleService.ruleForApplicationResource(application.getId(),
                        d.getResourceKey()).equipmentReturnGraceMinutes())
                .min().orElseGet(() -> bookingRuleService.ruleForApplication(application.getId()).equipmentReturnGraceMinutes());
        return application.getEndsAt().plusMinutes(minutes);
    }

    private boolean isOnsite(CampusUser actor, ActivityApplicationEntity application) {
        return application.getOnsiteId().equals(actor.id());
    }

    private boolean isOpen(String status) {
        return "CHECKED_OUT".equals(status) || "OVERDUE".equals(status);
    }

    private String assetStateLabel(String state) {
        return switch (state) {
            case "AVAILABLE" -> "可借";
            case "RESERVED" -> "已预留";
            case "LOANED" -> "已借出";
            case "MAINTENANCE" -> "维护中";
            case "BROKEN" -> "已损坏";
            case "MISSING" -> "缺失";
            case "RETIRED" -> "已停用";
            default -> state;
        };
    }

    private Instant toInstant(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private BusinessException failure(String code, String message) {
        return new BusinessException(code, message, HttpStatus.CONFLICT);
    }

    private BusinessException failure(String code, String message, HttpStatus status) {
        return new BusinessException(code, message, status);
    }

    private record Requirement(
            String resourceKey,
            String code,
            String name,
            int quantity
    ) {
    }

    private record AssetRow(
            UUID id,
            String equipmentKey,
            String assetCode,
            String state
    ) {
    }

    private record LoanRow(
            UUID id,
            UUID applicationId,
            UUID assetId,
            String equipmentKey,
            String assetCode,
            String equipmentName,
            String status
    ) {
    }
}
