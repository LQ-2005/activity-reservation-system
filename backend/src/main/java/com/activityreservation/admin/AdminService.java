package com.activityreservation.admin;

import com.activityreservation.audit.AuditService;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.campus.CampusEquipment;
import com.activityreservation.campus.CampusVenue;
import com.activityreservation.campus.MockCampusGateway;
import com.activityreservation.catalog.ResourceCatalogDtos;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.catalog.ResourceImageResolver;
import com.activityreservation.common.BusinessException;
import com.activityreservation.config.EquipmentAssetInitializer;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ResourceType;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AdminService {

    private final JdbcTemplate jdbcTemplate;
    private final MockCampusGateway campusGateway;
    private final EquipmentAssetInitializer assetInitializer;
    private final ResourceImageResolver imageResolver;
    private final ResourceCatalogService resourceCatalogService;
    private final BookingRuleService bookingRuleService;
    private final AuditService auditService;

    public AdminService(
            JdbcTemplate jdbcTemplate,
            MockCampusGateway campusGateway,
            EquipmentAssetInitializer assetInitializer,
            ResourceImageResolver imageResolver,
            ResourceCatalogService resourceCatalogService,
            BookingRuleService bookingRuleService,
            AuditService auditService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.campusGateway = campusGateway;
        this.assetInitializer = assetInitializer;
        this.imageResolver = imageResolver;
        this.resourceCatalogService = resourceCatalogService;
        this.bookingRuleService = bookingRuleService;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public AdminDtos.OverviewView overview() {
        List<AdminDtos.ResourceUsageView> usage = jdbcTemplate.query(
                """
                SELECT rc.resource_key, rc.name, rc.resource_type,
                       (SELECT count(*)
                        FROM resource_allocations ra
                        JOIN resource_commitments c ON c.id = ra.commitment_id
                        WHERE ra.resource_key = rc.resource_key) AS booking_count,
                       (SELECT COALESCE(sum(ra.quantity), 0)
                        FROM resource_allocations ra
                        JOIN resource_commitments c ON c.id = ra.commitment_id
                        WHERE ra.resource_key = rc.resource_key) AS allocated_quantity,
                       (SELECT count(*)
                        FROM equipment_loan l
                        WHERE l.equipment_key = rc.resource_key) AS loan_count,
                       (SELECT count(*)
                        FROM equipment_loan l
                        JOIN equipment_return r ON r.loan_id = l.id
                        WHERE l.equipment_key = rc.resource_key
                          AND r.condition_status <> 'GOOD') AS exception_count
                FROM resource_catalog rc
                ORDER BY booking_count DESC, loan_count DESC, rc.name
                LIMIT 12
                """,
                (resultSet, rowNumber) -> new AdminDtos.ResourceUsageView(
                        resultSet.getString("name"),
                        resultSet.getString("resource_type"),
                        resultSet.getLong("booking_count"),
                        resultSet.getLong("allocated_quantity"),
                        resultSet.getLong("loan_count"),
                        resultSet.getLong("exception_count")
                )
        );
        return new AdminDtos.OverviewView(
                count("SELECT count(*) FROM resource_catalog WHERE active = TRUE AND resource_type = 'VENUE'"),
                count("SELECT count(*) FROM resource_catalog WHERE active = TRUE AND resource_type = 'EQUIPMENT'"),
                count("SELECT COALESCE(sum(maintenance_count), 0) FROM resource_catalog WHERE resource_type = 'EQUIPMENT'"),
                count("""
                        SELECT count(*) FROM activity_applications
                        WHERE created_at >= date_trunc('month', CURRENT_TIMESTAMP)
                        """),
                count("SELECT count(*) FROM activity_applications WHERE status = 'CONFIRMED'"),
                count("SELECT count(*) FROM activity_applications WHERE status = 'COMPLETED'"),
                count("SELECT count(*) FROM activity_applications WHERE status = 'CANCELLED'"),
                count("SELECT count(*) FROM equipment_loan WHERE status IN ('CHECKED_OUT', 'OVERDUE')"),
                count("SELECT count(*) FROM equipment_loan WHERE status = 'EXCEPTION'"),
                count("SELECT count(*) FROM approval_tasks WHERE status = 'PENDING'")
                        + count("""
                                SELECT count(*) FROM change_request_item i
                                JOIN activity_change_request c ON c.id = i.change_request_id
                                WHERE c.status = 'PENDING' AND i.approval_status = 'PENDING'
                                """),
                usage
        );
    }

    @Transactional(readOnly = true)
    public List<AdminDtos.AdminResourceView> resources() {
        Map<String, ResourceCatalogDtos.ResourceView> available = resourceCatalogService
                .resources(null, null)
                .stream()
                .collect(Collectors.toMap(
                        ResourceCatalogDtos.ResourceView::key,
                        item -> item
                ));
        Map<String, Instant> nextMaintenance = jdbcTemplate.query(
                """
                SELECT ea.equipment_key, min(em.starts_at) AS next_at
                FROM equipment_maintenance em
                JOIN equipment_asset ea ON ea.id = em.asset_id
                WHERE em.status IN ('PLANNED', 'IN_PROGRESS')
                GROUP BY ea.equipment_key
                """,
                resultSet -> {
                    Map<String, Instant> values = new java.util.HashMap<>();
                    while (resultSet.next()) {
                        OffsetDateTime value = resultSet.getObject(
                                "next_at",
                                OffsetDateTime.class
                        );
                        values.put(
                                resultSet.getString("equipment_key"),
                                value == null ? null : value.toInstant()
                        );
                    }
                    return values;
                }
        );
        return jdbcTemplate.query(
                """
                SELECT resource_key, resource_type, resource_code, name, location,
                       capacity, opening_time, closing_time,
                       physical_quantity, maintenance_count,
                       active, image_url
                FROM resource_catalog
                ORDER BY resource_type, resource_code
                """,
                (resultSet, rowNumber) -> {
                    String key = resultSet.getString("resource_key");
                    ResourceType type = ResourceType.valueOf(resultSet.getString("resource_type"));
                    int physical = resultSet.getInt("physical_quantity");
                    int maintenance = resultSet.getInt("maintenance_count");
                    int availableQuantity = available.getOrDefault(
                            key,
                            new ResourceCatalogDtos.ResourceView(
                                    key, type, "", "", null, null, null, null,
                                    0, 0, false, "", ""
                            )
                    ).availableQuantity();
                    boolean active = resultSet.getBoolean("active");
                    String statusLabel = !active
                            ? "停用"
                            : type == ResourceType.VENUE
                                    ? "开放"
                                    : maintenance >= physical
                                            ? "维护中"
                                            : availableQuantity > 0 ? "可借" : "已借出";
                    Time opening = resultSet.getTime("opening_time");
                    Time closing = resultSet.getTime("closing_time");
                    return new AdminDtos.AdminResourceView(
                            key,
                            type,
                            resultSet.getString("resource_code"),
                            resultSet.getString("name"),
                            resultSet.getString("location"),
                            resultSet.getObject("capacity", Integer.class),
                            opening == null ? null : opening.toLocalTime().toString(),
                            closing == null ? null : closing.toLocalTime().toString(),
                            physical,
                            maintenance,
                            availableQuantity,
                            active,
                            statusLabel,
                            resultSet.getString("image_url"),
                            nextMaintenance.get(key)
                    );
                }
        );
    }

    @Transactional
    public AdminDtos.AdminResourceView saveResource(
            String actorId,
            ResourceType type,
            String code,
            AdminDtos.ResourceRequest request
    ) {
        String normalizedCode = code.trim();
        if (normalizedCode.isBlank()) {
            throw badRequest("资源编号不能为空");
        }
        String resourceKey = type.name() + ":" + normalizedCode;
        boolean exists = Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM resource_catalog WHERE resource_key = ?)",
                Boolean.class,
                resourceKey
        ));
        if (!exists
                && request.type() == type
                && !normalizedCode.equals(request.code().trim())) {
            throw badRequest("资源编号与目标资源不一致");
        }

        String name = request.name().trim();
        String location = trimToNull(request.location());
        int physicalQuantity = type == ResourceType.VENUE
                ? 1
                : nonNegative(request.physicalQuantity(), 1);
        int maintenanceCount = type == ResourceType.VENUE
                ? 0
                : Math.min(
                        nonNegative(request.maintenanceCount(), 0),
                        physicalQuantity
                );
        Integer capacity = null;
        String openingTime = null;
        String closingTime = null;
        if (type == ResourceType.VENUE) {
            capacity = request.capacity();
            if (capacity == null || capacity <= 0) {
                throw badRequest("场地容量必须大于 0");
            }
            openingTime = normalizeTime(request.openingTime(), "08:00");
            closingTime = normalizeTime(request.closingTime(), "22:00");
            if (!LocalTime.parse(closingTime).isAfter(LocalTime.parse(openingTime))) {
                throw badRequest("关闭时间必须晚于开放时间");
            }
        }
        String imageUrl = trimToNull(request.imageUrl());
        if (imageUrl == null) {
            imageUrl = type == ResourceType.VENUE
                    ? imageResolver.forVenue(normalizedCode)
                    : imageResolver.forEquipment(normalizedCode);
        }
        if (exists) {
            jdbcTemplate.queryForList("SELECT resource_key FROM resource_locks WHERE resource_key=? FOR UPDATE", resourceKey);
        }
        Boolean currentActive = exists
                ? jdbcTemplate.queryForObject(
                        "SELECT active FROM resource_catalog WHERE resource_key = ?",
                        Boolean.class,
                        resourceKey
                )
                : null;
        boolean active = request.active() == null
                ? !Boolean.FALSE.equals(currentActive)
                : request.active();

        if (exists) {
            jdbcTemplate.update(
                    """
                    UPDATE resource_catalog
                    SET name = ?, location = ?, capacity = ?,
                        opening_time = ?, closing_time = ?,
                        physical_quantity = ?, maintenance_count = ?,
                        image_url = ?, active = ?, admin_managed = TRUE,
                        updated_at = CURRENT_TIMESTAMP,
                        entity_version = entity_version + 1
                    WHERE resource_key = ?
                    """,
                    name,
                    location,
                    capacity,
                    openingTime == null ? null : Time.valueOf(openingTime + ":00"),
                    closingTime == null ? null : Time.valueOf(closingTime + ":00"),
                    physicalQuantity,
                    maintenanceCount,
                    imageUrl,
                    active,
                    resourceKey
            );
        } else {
            jdbcTemplate.update(
                    """
                    INSERT INTO resource_catalog (
                        resource_key, resource_type, resource_code, name, location,
                        capacity, opening_time, closing_time,
                        physical_quantity, maintenance_count,
                        image_url, active, admin_managed
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                    """,
                    resourceKey,
                    type.name(),
                    normalizedCode,
                    name,
                    location,
                    capacity,
                    openingTime == null ? null : Time.valueOf(openingTime + ":00"),
                    closingTime == null ? null : Time.valueOf(closingTime + ":00"),
                    physicalQuantity,
                    maintenanceCount,
                    imageUrl,
                    active
            );
            jdbcTemplate.update(
                    """
                    INSERT INTO resource_locks (resource_key, entity_version)
                    VALUES (?, 0)
                    ON CONFLICT (resource_key) DO NOTHING
                    """,
                    resourceKey
            );
        }

        if (type == ResourceType.VENUE) {
            boolean doorEnabled = campusGateway.venues().stream()
                    .filter(item -> item.code().equals(normalizedCode))
                    .findFirst()
                    .map(CampusVenue::doorEnabled)
                    .orElse(false);
            campusGateway.upsertVenue(new CampusVenue(
                    normalizedCode,
                    name,
                    location == null ? "校园场地" : location,
                    capacity,
                    openingTime,
                    closingTime,
                    doorEnabled
            ));
        } else {
            CampusEquipment equipment = new CampusEquipment(
                    normalizedCode,
                    name,
                    physicalQuantity,
                    maintenanceCount
            );
            campusGateway.upsertEquipment(equipment);
            assetInitializer.ensureAssets(equipment);
        }

        auditService.recordOperation(
                actorId,
                exists ? "RESOURCE_UPDATED" : "RESOURCE_CREATED",
                "RESOURCE_CATALOG",
                UUID.nameUUIDFromBytes(resourceKey.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                null,
                Map.of(
                        "resourceKey", resourceKey,
                        "name", name,
                        "type", type.name(),
                        "physicalQuantity", physicalQuantity,
                        "maintenanceCount", maintenanceCount
                ),
                Map.of("adminManaged", true)
        );
        return resources().stream()
                .filter(item -> item.key().equals(resourceKey))
                .findFirst()
                .orElseThrow();
    }

    @Transactional(readOnly = true)
    public AdminDtos.RuleView rules() {
        return rules(null);
    }

    @Transactional(readOnly = true)
    public AdminDtos.RuleView rules(String resourceKey) {
        String normalized = resourceKey == null || resourceKey.isBlank()
                ? null
                : resourceKey.trim();
        return new AdminDtos.RuleView(
                bookingRuleService.currentForResource(normalized),
                bookingRuleService.futureConfirmedImpact(normalized)
        );
    }

    @Transactional
    public AdminDtos.RuleView updateRules(
            String actorId,
            AdminDtos.RuleUpdateRequest request
    ) {
        return updateRules(actorId, null, request);
    }

    @Transactional
    public AdminDtos.RuleView updateRules(
            String actorId,
            String resourceKey,
            AdminDtos.RuleUpdateRequest request
    ) {
        String normalized = resourceKey == null || resourceKey.isBlank()
                ? null
                : resourceKey.trim();
        var rule = bookingRuleService.update(
                actorId,
                normalized,
                request.cancelDeadlineMinutes(),
                request.checkInOpenMinutesBefore(),
                request.checkInCloseMinutesAfter(),
                request.equipmentReturnGraceMinutes(),
                request.setupBufferMinutes(),
                request.cleanupBufferMinutes(),
                request.minimumNoticeMinutes(),
                request.maximumAdvanceDays()
        );
        return new AdminDtos.RuleView(
                rule,
                bookingRuleService.futureConfirmedImpact(normalized)
        );
    }

    @Transactional(readOnly = true)
    public List<AdminDtos.UserAdminView> users() {
        List<UserRow> users = jdbcTemplate.query(
                """
                SELECT a.user_id, a.username, a.enabled,
                       p.display_name, p.department
                FROM auth_account a
                JOIN campus_user_projection p ON p.user_id = a.user_id
                WHERE p.active = TRUE
                ORDER BY a.username
                """,
                (resultSet, rowNumber) -> new UserRow(
                        resultSet.getString("user_id"),
                        resultSet.getString("username"),
                        resultSet.getString("display_name"),
                        resultSet.getString("department"),
                        resultSet.getBoolean("enabled")
                )
        );
        List<String> allVenueKeys = resourceKeys(ResourceType.VENUE);
        List<String> allEquipmentKeys = resourceKeys(ResourceType.EQUIPMENT);
        List<AdminDtos.UserAdminView> result = new ArrayList<>();
        for (UserRow user : users) {
            List<ActorRole> roles = jdbcTemplate.queryForList(
                            """
                            SELECT role FROM campus_user_role
                            WHERE user_id = ?
                            ORDER BY role
                            """,
                            String.class,
                            user.userId()
                    )
                    .stream()
                    .map(ActorRole::valueOf)
                    .toList();
            List<String> scopes = jdbcTemplate.queryForList(
                    """
                    SELECT resource_key FROM campus_user_resource_scope
                    WHERE user_id = ?
                    """,
                    String.class,
                    user.userId()
            );
            boolean allResources = roles.contains(ActorRole.SYSTEM_ADMIN);
            boolean allVenues = allResources || scopes.containsAll(allVenueKeys);
            boolean allEquipment = allResources || scopes.containsAll(allEquipmentKeys);
            List<String> venueKeys = allVenues
                    ? allVenueKeys
                    : scopes.stream()
                            .filter(key -> key.startsWith("VENUE:"))
                            .sorted()
                            .toList();
            List<String> equipmentKeys = allEquipment
                    ? allEquipmentKeys
                    : scopes.stream()
                            .filter(key -> key.startsWith("EQUIPMENT:"))
                            .sorted()
                            .toList();
            result.add(new AdminDtos.UserAdminView(
                    user.userId(),
                    user.username(),
                    user.displayName(),
                    user.department(),
                    user.enabled(),
                    roles,
                    allVenues,
                    allEquipment,
                    venueKeys,
                    equipmentKeys,
                    scopes.size()
            ));
        }
        return result;
    }

    @Transactional
    public AdminDtos.UserAdminView updatePermissions(
            String actorId,
            String userId,
            AdminDtos.UpdatePermissionsRequest request
    ) {
        String targetUsername = jdbcTemplate.queryForList(
                        "SELECT username FROM auth_account WHERE user_id = ?",
                        String.class,
                        userId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "USER_NOT_FOUND",
                        "用户不存在",
                        HttpStatus.NOT_FOUND
                ));
        List<ActorRole> oldRoles = jdbcTemplate.queryForList(
                        "SELECT role FROM campus_user_role WHERE user_id = ?",
                        String.class,
                        userId
                )
                .stream()
                .map(ActorRole::valueOf)
                .toList();
        LinkedHashSet<ActorRole> roles = new LinkedHashSet<>(request.roles());
        if (roles.isEmpty()) {
            throw badRequest("至少需要保留一个角色");
        }
        if (oldRoles.contains(ActorRole.SYSTEM_ADMIN)
                && !roles.contains(ActorRole.SYSTEM_ADMIN)) {
            Integer otherAdmins = jdbcTemplate.queryForObject(
                    """
                    SELECT count(DISTINCT user_id)
                    FROM campus_user_role
                    WHERE role = 'SYSTEM_ADMIN'
                      AND user_id <> ?
                    """,
                    Integer.class,
                    userId
            );
            if (otherAdmins == null || otherAdmins == 0) {
                throw new BusinessException(
                        "LAST_SYSTEM_ADMIN",
                        "不能移除最后一个系统管理员",
                        HttpStatus.CONFLICT
                );
            }
        }

        jdbcTemplate.update("DELETE FROM campus_user_role WHERE user_id = ?", userId);
        for (ActorRole role : roles) {
            jdbcTemplate.update(
                    "INSERT INTO campus_user_role (user_id, role) VALUES (?, ?)",
                    userId,
                    role.name()
            );
        }
        jdbcTemplate.update(
                """
                UPDATE campus_user_projection
                SET role = ?, scopes_configured = TRUE
                WHERE user_id = ?
                """,
                roles.iterator().next().name(),
                userId
        );
        jdbcTemplate.update(
                "DELETE FROM campus_user_resource_scope WHERE user_id = ?",
                userId
        );
        List<String> allowedVenues = resourceKeys(ResourceType.VENUE);
        List<String> allowedEquipment = resourceKeys(ResourceType.EQUIPMENT);
        List<String> selectedVenues = request.allVenues()
                ? allowedVenues
                : request.venueKeys() == null
                        ? List.of()
                        : request.venueKeys().stream()
                                .filter(allowedVenues::contains)
                                .distinct()
                                .sorted()
                                .toList();
        List<String> selectedEquipment = request.allEquipment()
                ? allowedEquipment
                : request.equipmentKeys() == null
                        ? List.of()
                        : request.equipmentKeys().stream()
                                .filter(allowedEquipment::contains)
                                .distinct()
                                .sorted()
                                .toList();
        insertScopes(userId, selectedVenues, roles);
        insertScopes(userId, selectedEquipment, roles);
        auditService.recordOperation(
                actorId,
                "USER_PERMISSIONS_UPDATED",
                "USER",
                UUID.nameUUIDFromBytes(userId.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                Map.of("roles", oldRoles.stream().map(Enum::name).toList()),
                Map.of("roles", roles.stream().map(Enum::name).toList()),
                Map.of(
                        "userId", userId,
                        "username", targetUsername,
                        "allVenues", request.allVenues(),
                        "allEquipment", request.allEquipment(),
                        "venueCount", selectedVenues.size(),
                        "equipmentCount", selectedEquipment.size()
                )
        );
        return users().stream()
                .filter(item -> item.userId().equals(userId))
                .findFirst()
                .orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<AdminDtos.AssetAdminView> assets(String equipmentKey, String state) {
        StringBuilder sql = new StringBuilder(
                """
                SELECT a.id, a.equipment_key, rc.name AS equipment_name,
                       a.asset_code, a.serial_number, a.state,
                       a.current_location, a.notes,
                       EXISTS (
                           SELECT 1 FROM equipment_loan l
                           WHERE l.asset_id = a.id
                             AND l.status IN ('CHECKED_OUT', 'OVERDUE')
                       ) AS active_loan
                FROM equipment_asset a
                JOIN resource_catalog rc ON rc.resource_key = a.equipment_key
                WHERE 1 = 1
                """
        );
        List<Object> arguments = new ArrayList<>();
        if (equipmentKey != null && !equipmentKey.isBlank()) {
            sql.append(" AND a.equipment_key = ?");
            arguments.add(equipmentKey);
        }
        if (state != null && !state.isBlank()) {
            sql.append(" AND a.state = ?");
            arguments.add(state);
        }
        sql.append(" ORDER BY a.equipment_key, a.asset_code");
        return jdbcTemplate.query(
                sql.toString(),
                (resultSet, rowNumber) -> new AdminDtos.AssetAdminView(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("equipment_key"),
                        resultSet.getString("equipment_name"),
                        resultSet.getString("asset_code"),
                        resultSet.getString("serial_number"),
                        resultSet.getString("state"),
                        resultSet.getString("current_location"),
                        resultSet.getString("notes"),
                        resultSet.getBoolean("active_loan")
                ),
                arguments.toArray()
        );
    }

    @Transactional
    public AdminDtos.AssetAdminView updateAsset(
            String actorId,
            UUID assetId,
            AdminDtos.UpdateAssetRequest request
    ) {
        AssetLockRow asset = lockAsset(assetId);
        if ("LOANED".equals(asset.state()) || hasActiveLoan(assetId)) {
            throw new BusinessException(
                    "ASSET_CURRENTLY_LOANED",
                    "设备正在借出中，请先完成归还验收",
                    HttpStatus.CONFLICT
            );
        }
        LinkedHashSet<String> allowedStates = new LinkedHashSet<>(List.of(
                "AVAILABLE",
                "MAINTENANCE",
                "BROKEN",
                "MISSING",
                "RETIRED"
        ));
        String nextState = request.state().trim().toUpperCase();
        if (!allowedStates.contains(nextState)) {
            throw badRequest("该设备状态不能手动设置");
        }
        jdbcTemplate.update(
                """
                UPDATE equipment_asset
                SET state = ?,
                    current_location = ?,
                    notes = ?,
                    updated_at = CURRENT_TIMESTAMP,
                    entity_version = entity_version + 1
                WHERE id = ?
                """,
                nextState,
                trimToNull(request.currentLocation()),
                trimToNull(request.notes()),
                assetId
        );
        syncMaintenanceCount(asset.equipmentKey());
        auditService.recordOperation(
                actorId,
                "EQUIPMENT_ASSET_UPDATED",
                "EQUIPMENT_ASSET",
                assetId,
                Map.of("state", asset.state()),
                Map.of("state", nextState),
                Map.of(
                        "equipmentKey", asset.equipmentKey(),
                        "assetCode", asset.assetCode()
                )
        );
        return assets(asset.equipmentKey(), null).stream()
                .filter(item -> item.id().equals(assetId))
                .findFirst()
                .orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<AdminDtos.MaintenanceView> maintenance(String assetId, String status) {
        StringBuilder sql = new StringBuilder(
                """
                SELECT m.id, m.asset_id, a.asset_code, a.equipment_key,
                       rc.name AS equipment_name, m.maintenance_type, m.status,
                       m.starts_at, m.ends_at, m.description,
                       m.handled_by, m.created_by, m.created_at
                FROM equipment_maintenance m
                JOIN equipment_asset a ON a.id = m.asset_id
                JOIN resource_catalog rc ON rc.resource_key = a.equipment_key
                WHERE 1 = 1
                """
        );
        List<Object> arguments = new ArrayList<>();
        if (assetId != null && !assetId.isBlank()) {
            sql.append(" AND m.asset_id = ?");
            arguments.add(UUID.fromString(assetId));
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND m.status = ?");
            arguments.add(status);
        }
        sql.append(" ORDER BY m.starts_at DESC, m.created_at DESC");
        return jdbcTemplate.query(
                sql.toString(),
                (resultSet, rowNumber) -> new AdminDtos.MaintenanceView(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("asset_id", UUID.class),
                        resultSet.getString("asset_code"),
                        resultSet.getString("equipment_key"),
                        resultSet.getString("equipment_name"),
                        resultSet.getString("maintenance_type"),
                        resultSet.getString("status"),
                        toInstant(resultSet, "starts_at"),
                        toInstant(resultSet, "ends_at"),
                        resultSet.getString("description"),
                        resultSet.getString("handled_by"),
                        resultSet.getString("created_by"),
                        toInstant(resultSet, "created_at")
                ),
                arguments.toArray()
        );
    }

    @Transactional
    public AdminDtos.MaintenanceView createMaintenance(
            String actorId,
            AdminDtos.CreateMaintenanceRequest request
    ) {
        String type = request.maintenanceType().trim().toUpperCase();
        if (!List.of("PREVENTIVE", "REPAIR", "INSPECTION", "RETIREMENT").contains(type)) {
            throw badRequest("维护类型不正确");
        }
        if (request.endsAt() != null
                && !request.endsAt().isAfter(request.startsAt())) {
            throw badRequest("维护结束时间必须晚于开始时间");
        }
        AssetLockRow asset = lockAsset(request.assetId());
        if ("LOANED".equals(asset.state()) || hasActiveLoan(asset.id())) {
            throw new BusinessException(
                    "ASSET_CURRENTLY_LOANED",
                    "设备正在借出中，不能创建维护任务",
                    HttpStatus.CONFLICT
            );
        }
        OffsetDateTime startsAt = shanghaiOffset(request.startsAt());
        OffsetDateTime endsAt = request.endsAt() == null
                ? null
                : shanghaiOffset(request.endsAt());
        boolean startsNow = !startsAt.isAfter(
                OffsetDateTime.now(ZoneId.of("Asia/Shanghai"))
        );
        String status = startsNow ? "IN_PROGRESS" : "PLANNED";
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                """
                INSERT INTO equipment_maintenance (
                    id, asset_id, maintenance_type, status,
                    starts_at, ends_at, description, handled_by,
                    created_by, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """,
                id,
                asset.id(),
                type,
                status,
                startsAt,
                endsAt,
                trimToNull(request.description()),
                startsNow ? actorId : null,
                actorId
        );
        if (startsNow) {
            updateAssetState(asset.id(), "MAINTENANCE");
            syncMaintenanceCount(asset.equipmentKey());
        }
        auditService.recordOperation(
                actorId,
                "EQUIPMENT_MAINTENANCE_CREATED",
                "EQUIPMENT_MAINTENANCE",
                id,
                null,
                Map.of("status", status, "maintenanceType", type),
                Map.of(
                        "assetId", asset.id().toString(),
                        "assetCode", asset.assetCode()
                )
        );
        return maintenance(asset.id().toString(), null).stream()
                .filter(item -> item.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public AdminDtos.MaintenanceView updateMaintenanceStatus(
            String actorId,
            UUID maintenanceId,
            String requestedStatus
    ) {
        String nextStatus = requestedStatus.trim().toUpperCase();
        if (!List.of("IN_PROGRESS", "COMPLETED", "CANCELLED").contains(nextStatus)) {
            throw badRequest("不支持的维护状态");
        }
        MaintenanceRow row = lockMaintenance(maintenanceId);
        if (List.of("COMPLETED", "CANCELLED").contains(row.status())) {
            throw new BusinessException(
                    "MAINTENANCE_ALREADY_CLOSED",
                    "该维护任务已经结束",
                    HttpStatus.CONFLICT
            );
        }
        AssetLockRow asset = lockAsset(row.assetId());
        if ("IN_PROGRESS".equals(nextStatus)) {
            if (!"PLANNED".equals(row.status())) {
                throw badRequest("只有计划中的维护任务可以开始");
            }
            if ("LOANED".equals(asset.state()) || hasActiveLoan(asset.id())) {
                throw new BusinessException(
                        "ASSET_CURRENTLY_LOANED",
                        "设备正在借出中，不能开始维护",
                        HttpStatus.CONFLICT
                );
            }
            updateAssetState(asset.id(), "MAINTENANCE");
            jdbcTemplate.update(
                    """
                    UPDATE equipment_maintenance
                    SET status = 'IN_PROGRESS',
                        handled_by = ?,
                        starts_at = LEAST(starts_at, CURRENT_TIMESTAMP)
                    WHERE id = ?
                    """,
                    actorId,
                    maintenanceId
            );
        } else if ("COMPLETED".equals(nextStatus)) {
            if (!"IN_PROGRESS".equals(row.status())) {
                throw badRequest("只有进行中的维护任务可以完成");
            }
            String stateAfter = "RETIREMENT".equals(row.maintenanceType())
                    ? "RETIRED"
                    : "AVAILABLE";
            updateAssetState(asset.id(), stateAfter);
            jdbcTemplate.update(
                    """
                    UPDATE equipment_maintenance
                    SET status = 'COMPLETED',
                        handled_by = ?,
                        ends_at = COALESCE(ends_at, CURRENT_TIMESTAMP)
                    WHERE id = ?
                    """,
                    actorId,
                    maintenanceId
            );
        } else {
            jdbcTemplate.update(
                    """
                    UPDATE equipment_maintenance
                    SET status = 'CANCELLED',
                        handled_by = ?
                    WHERE id = ?
                    """,
                    actorId,
                    maintenanceId
            );
            if ("IN_PROGRESS".equals(row.status()) && "MAINTENANCE".equals(asset.state())) {
                updateAssetState(asset.id(), "AVAILABLE");
            }
        }
        syncMaintenanceCount(asset.equipmentKey());
        auditService.recordOperation(
                actorId,
                "EQUIPMENT_MAINTENANCE_" + nextStatus,
                "EQUIPMENT_MAINTENANCE",
                maintenanceId,
                Map.of("status", row.status()),
                Map.of("status", nextStatus),
                Map.of(
                        "assetId", asset.id().toString(),
                        "assetCode", asset.assetCode()
                )
        );
        return maintenance(asset.id().toString(), null).stream()
                .filter(item -> item.id().equals(maintenanceId))
                .findFirst()
                .orElseThrow();
    }

    @Transactional
    public int processDueMaintenance() {
        List<UUID> dueStarts = jdbcTemplate.queryForList(
                """
                SELECT m.id
                FROM equipment_maintenance m
                JOIN equipment_asset a ON a.id = m.asset_id
                WHERE m.status = 'PLANNED'
                  AND m.starts_at <= CURRENT_TIMESTAMP
                  AND a.state <> 'LOANED'
                  AND NOT EXISTS (
                      SELECT 1 FROM equipment_loan l
                      WHERE l.asset_id = a.id
                        AND l.status IN ('CHECKED_OUT', 'OVERDUE')
                  )
                ORDER BY m.starts_at
                """,
                UUID.class
        );
        int processed = 0;
        for (UUID id : dueStarts) {
            updateMaintenanceStatus("system:maintenance", id, "IN_PROGRESS");
            processed++;
        }
        List<UUID> dueCompletions = jdbcTemplate.queryForList(
                """
                SELECT id
                FROM equipment_maintenance
                WHERE status = 'IN_PROGRESS'
                  AND ends_at IS NOT NULL
                  AND ends_at <= CURRENT_TIMESTAMP
                ORDER BY ends_at
                """,
                UUID.class
        );
        for (UUID id : dueCompletions) {
            updateMaintenanceStatus("system:maintenance", id, "COMPLETED");
            processed++;
        }
        return processed;
    }

    private void insertScopes(
            String userId,
            List<String> resourceKeys,
            LinkedHashSet<ActorRole> roles
    ) {
        resourceKeys.forEach(resourceKey -> {
            String permission = resourceKey.startsWith("EQUIPMENT:")
                    ? "MANAGE"
                    : roles.contains(ActorRole.VENUE_APPROVER)
                            || roles.contains(ActorRole.SYSTEM_ADMIN)
                            ? "APPROVE"
                            : "MANAGE";
            jdbcTemplate.update(
                """
                INSERT INTO campus_user_resource_scope (
                    id, user_id, resource_key, permission
                ) VALUES (?, ?, ?, ?)
                ON CONFLICT (user_id, resource_key, permission) DO NOTHING
                """,
                UUID.randomUUID(),
                userId,
                resourceKey,
                permission
            );
        });
    }

    private List<String> resourceKeys(ResourceType type) {
        return jdbcTemplate.queryForList(
                """
                SELECT resource_key
                FROM resource_catalog
                WHERE resource_type = ? AND active = TRUE
                ORDER BY resource_key
                """,
                String.class,
                type.name()
        );
    }

    private AssetLockRow lockAsset(UUID assetId) {
        return jdbcTemplate.query(
                        """
                        SELECT id, equipment_key, asset_code, state
                        FROM equipment_asset
                        WHERE id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> new AssetLockRow(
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

    private MaintenanceRow lockMaintenance(UUID maintenanceId) {
        return jdbcTemplate.query(
                        """
                        SELECT id, asset_id, maintenance_type, status
                        FROM equipment_maintenance
                        WHERE id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> new MaintenanceRow(
                                resultSet.getObject("id", UUID.class),
                                resultSet.getObject("asset_id", UUID.class),
                                resultSet.getString("maintenance_type"),
                                resultSet.getString("status")
                        ),
                        maintenanceId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "MAINTENANCE_NOT_FOUND",
                        "维护任务不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private boolean hasActiveLoan(UUID assetId) {
        Boolean active = jdbcTemplate.queryForObject(
                """
                SELECT EXISTS (
                    SELECT 1
                    FROM equipment_loan
                    WHERE asset_id = ?
                      AND status IN ('CHECKED_OUT', 'OVERDUE')
                )
                """,
                Boolean.class,
                assetId
        );
        return Boolean.TRUE.equals(active);
    }

    private void updateAssetState(UUID assetId, String state) {
        jdbcTemplate.update(
                """
                UPDATE equipment_asset
                SET state = ?,
                    updated_at = CURRENT_TIMESTAMP,
                    entity_version = entity_version + 1
                WHERE id = ?
                """,
                state,
                assetId
        );
    }

    private void syncMaintenanceCount(String equipmentKey) {
        jdbcTemplate.update(
                """
                UPDATE resource_catalog
                SET maintenance_count = (
                        SELECT count(*)
                        FROM equipment_asset
                        WHERE equipment_key = ?
                          AND state = 'MAINTENANCE'
                    ),
                    admin_managed = TRUE,
                    updated_at = CURRENT_TIMESTAMP
                WHERE resource_key = ?
                """,
                equipmentKey,
                equipmentKey
        );
    }

    private OffsetDateTime shanghaiOffset(java.time.LocalDateTime value) {
        return value.atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime();
    }

    private Instant toInstant(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private int nonNegative(Integer value, int defaultValue) {
        int resolved = value == null ? defaultValue : value;
        if (resolved < 0) {
            throw badRequest("数量不能小于 0");
        }
        return resolved;
    }

    private String normalizeTime(String value, String fallback) {
        String resolved = value == null || value.isBlank() ? fallback : value.trim();
        try {
            return LocalTime.parse(resolved).toString();
        } catch (Exception exception) {
            throw badRequest("时间格式不正确：" + value);
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private BusinessException badRequest(String message) {
        return new BusinessException("INVALID_ADMIN_DATA", message, HttpStatus.BAD_REQUEST);
    }

    private record UserRow(
            String userId,
            String username,
            String displayName,
            String department,
            boolean enabled
    ) {
    }

    private record AssetLockRow(
            UUID id,
            String equipmentKey,
            String assetCode,
            String state
    ) {
    }

    private record MaintenanceRow(
            UUID id,
            UUID assetId,
            String maintenanceType,
            String status
    ) {
    }
}
