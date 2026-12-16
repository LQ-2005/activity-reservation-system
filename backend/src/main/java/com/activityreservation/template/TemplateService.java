package com.activityreservation.template;

import com.activityreservation.audit.AuditService;
import com.activityreservation.auth.AuthRepository;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ResourceType;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class TemplateService {

    private final JdbcTemplate jdbcTemplate;
    private final AuthRepository authRepository;
    private final ResourceCatalogService catalogService;
    private final AuditService auditService;

    public TemplateService(
            JdbcTemplate jdbcTemplate,
            AuthRepository authRepository,
            ResourceCatalogService catalogService,
            AuditService auditService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.authRepository = authRepository;
        this.catalogService = catalogService;
        this.auditService = auditService;
    }

    @Transactional
    public TemplateDtos.TemplateView create(
            String actorId,
            TemplateDtos.CreateTemplateRequest request
    ) {
        CampusUser actor = requireActor(actorId);
        validateResources(request.resources());
        UUID id = UUID.randomUUID();
        try {
            jdbcTemplate.update(
                    """
                    INSERT INTO activity_template (
                        id, owner_id, name, description,
                        default_participant_count,
                        setup_buffer_minutes, cleanup_buffer_minutes,
                        active, usage_count
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, TRUE, 0)
                    """,
                    id,
                    actor.id(),
                    request.name().trim(),
                    trimToNull(request.description()),
                    request.participantCount(),
                    request.setupBufferMinutes(),
                    request.cleanupBufferMinutes()
            );
        } catch (org.springframework.dao.DuplicateKeyException exception) {
            throw new BusinessException(
                    "TEMPLATE_NAME_EXISTS",
                    "当前账号已经存在同名模板",
                    HttpStatus.CONFLICT
            );
        }
        for (TemplateDtos.ResourceRequest resource : request.resources()) {
            String resourceKey = resource.resourceType().name() + ":" + resource.resourceCode();
            jdbcTemplate.update(
                    """
                    INSERT INTO activity_template_resource (
                        id, template_id, resource_key, quantity,
                        setup_buffer_minutes, cleanup_buffer_minutes
                    ) VALUES (?, ?, ?, ?, ?, ?)
                    """,
                    UUID.randomUUID(),
                    id,
                    resourceKey,
                    resource.quantity(),
                    request.setupBufferMinutes(),
                    request.cleanupBufferMinutes()
            );
        }
        auditService.recordOperation(
                actor.id(),
                "ACTIVITY_TEMPLATE_CREATED",
                "ACTIVITY_TEMPLATE",
                id,
                null,
                Map.of(
                        "name", request.name().trim(),
                        "resourceCount", request.resources().size()
                ),
                Map.of("participantCount", request.participantCount())
        );
        return loadView(id);
    }

    @Transactional(readOnly = true)
    public List<TemplateDtos.TemplateView> mine(String actorId) {
        CampusUser actor = requireActor(actorId);
        return jdbcTemplate.queryForList(
                        """
                        SELECT id
                        FROM activity_template
                        WHERE owner_id = ?
                          AND active = TRUE
                        ORDER BY updated_at DESC, created_at DESC
                        """,
                        UUID.class,
                        actor.id()
                )
                .stream()
                .map(this::loadView)
                .toList();
    }

    @Transactional
    public TemplateDtos.TemplateView use(String actorId, UUID templateId) {
        CampusUser actor = requireActor(actorId);
        TemplateRow template = lockTemplate(templateId);
        requireOwner(actor, template);
        if (!template.active()) {
            throw new BusinessException(
                    "TEMPLATE_DISABLED",
                    "该模板已停用",
                    HttpStatus.CONFLICT
            );
        }
        jdbcTemplate.update(
                """
                UPDATE activity_template
                SET usage_count = usage_count + 1,
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                templateId
        );
        auditService.recordOperation(
                actor.id(),
                "ACTIVITY_TEMPLATE_USED",
                "ACTIVITY_TEMPLATE",
                templateId,
                null,
                Map.of("usageCount", template.usageCount() + 1),
                Map.of("mode", "FILL_DRAFT")
        );
        return loadView(templateId);
    }

    @Transactional
    public void deactivate(String actorId, UUID templateId) {
        CampusUser actor = requireActor(actorId);
        TemplateRow template = lockTemplate(templateId);
        requireOwner(actor, template);
        if (!template.active()) {
            return;
        }
        jdbcTemplate.update(
                """
                UPDATE activity_template
                SET active = FALSE,
                    updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                templateId
        );
        auditService.recordOperation(
                actor.id(),
                "ACTIVITY_TEMPLATE_DISABLED",
                "ACTIVITY_TEMPLATE",
                templateId,
                Map.of("active", true),
                Map.of("active", false),
                null
        );
    }

    private void validateResources(List<TemplateDtos.ResourceRequest> resources) {
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        int venueCount = 0;
        for (TemplateDtos.ResourceRequest resource : resources) {
            String code = resource.resourceCode().trim();
            String key = resource.resourceType().name() + ":" + code;
            if (!keys.add(key)) {
                throw new BusinessException(
                        "DUPLICATE_TEMPLATE_RESOURCE",
                        "模板中不能重复添加同一资源",
                        HttpStatus.BAD_REQUEST
                );
            }
            if (!catalogService.isActive(key)) {
                throw new BusinessException(
                        "RESOURCE_DISABLED",
                        "模板不能包含已停用资源",
                        HttpStatus.BAD_REQUEST
                );
            }
            if (resource.resourceType() == ResourceType.VENUE) {
                venueCount++;
            }
        }
        if (venueCount != 1) {
            throw new BusinessException(
                    "VENUE_REQUIRED",
                    "活动模板必须且只能包含一个场地",
                    HttpStatus.BAD_REQUEST
            );
        }
    }

    private TemplateDtos.TemplateView loadView(UUID templateId) {
        TemplateRow template = jdbcTemplate.query(
                        """
                        SELECT id, owner_id, name, description,
                               default_participant_count,
                               setup_buffer_minutes, cleanup_buffer_minutes,
                               active, usage_count, created_at
                        FROM activity_template
                        WHERE id = ?
                        """,
                        (resultSet, rowNumber) -> templateRow(resultSet),
                        templateId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "TEMPLATE_NOT_FOUND",
                        "活动模板不存在",
                        HttpStatus.NOT_FOUND
                ));
        List<TemplateDtos.TemplateResourceView> resources = jdbcTemplate.query(
                """
                SELECT tr.resource_key, tr.quantity, rc.resource_type,
                       rc.resource_code, rc.name
                FROM activity_template_resource tr
                JOIN resource_catalog rc ON rc.resource_key = tr.resource_key
                WHERE tr.template_id = ?
                ORDER BY rc.resource_type, rc.resource_code
                """,
                (resultSet, rowNumber) -> new TemplateDtos.TemplateResourceView(
                        ResourceType.valueOf(resultSet.getString("resource_type")),
                        resultSet.getString("resource_code"),
                        resultSet.getString("resource_key"),
                        resultSet.getString("name"),
                        resultSet.getInt("quantity")
                ),
                templateId
        );
        return new TemplateDtos.TemplateView(
                template.id(),
                template.name(),
                template.description(),
                template.participantCount(),
                template.setupBufferMinutes(),
                template.cleanupBufferMinutes(),
                template.active(),
                template.usageCount(),
                template.createdAt(),
                resources
        );
    }

    private TemplateRow lockTemplate(UUID templateId) {
        return jdbcTemplate.query(
                        """
                        SELECT id, owner_id, name, description,
                               default_participant_count,
                               setup_buffer_minutes, cleanup_buffer_minutes,
                               active, usage_count, created_at
                        FROM activity_template
                        WHERE id = ?
                        FOR UPDATE
                        """,
                        (resultSet, rowNumber) -> templateRow(resultSet),
                        templateId
                )
                .stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "TEMPLATE_NOT_FOUND",
                        "活动模板不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private TemplateRow templateRow(ResultSet resultSet) throws SQLException {
        OffsetDateTime createdAt = resultSet.getObject("created_at", OffsetDateTime.class);
        return new TemplateRow(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("owner_id"),
                resultSet.getString("name"),
                resultSet.getString("description"),
                resultSet.getInt("default_participant_count"),
                resultSet.getInt("setup_buffer_minutes"),
                resultSet.getInt("cleanup_buffer_minutes"),
                resultSet.getBoolean("active"),
                resultSet.getInt("usage_count"),
                createdAt == null ? Instant.EPOCH : createdAt.toInstant()
        );
    }

    private CampusUser requireActor(String actorId) {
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
                    "当前账号不能使用活动模板",
                    HttpStatus.FORBIDDEN
            );
        }
        return actor;
    }

    private void requireOwner(CampusUser actor, TemplateRow template) {
        if (!actor.id().equals(template.ownerId())
                && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
            throw new BusinessException(
                    "TEMPLATE_ACCESS_DENIED",
                    "不能使用其他账号的活动模板",
                    HttpStatus.FORBIDDEN
            );
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record TemplateRow(
            UUID id,
            String ownerId,
            String name,
            String description,
            int participantCount,
            int setupBufferMinutes,
            int cleanupBufferMinutes,
            boolean active,
            int usageCount,
            Instant createdAt
    ) {
    }
}
