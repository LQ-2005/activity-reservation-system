package com.activityreservation.config;

import com.activityreservation.campus.CampusEquipment;
import com.activityreservation.campus.CampusGateway;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.campus.CampusVenue;
import com.activityreservation.campus.MockCampusGateway;
import com.activityreservation.catalog.ResourceImageResolver;
import com.activityreservation.domain.ResourceType;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.Time;
import java.util.List;
import java.util.UUID;

@Component
@Order(10)
public class CampusCatalogSynchronizer implements ApplicationRunner {

    private final CampusGateway campusGateway;
    private final JdbcTemplate jdbcTemplate;
    private final ResourceImageResolver imageResolver;

    public CampusCatalogSynchronizer(
            CampusGateway campusGateway,
            JdbcTemplate jdbcTemplate,
            ResourceImageResolver imageResolver
    ) {
        this.campusGateway = campusGateway;
        this.jdbcTemplate = jdbcTemplate;
        this.imageResolver = imageResolver;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        campusGateway.venues().forEach(this::upsertVenue);
        campusGateway.equipment().forEach(this::upsertEquipment);
        campusGateway.users().forEach(this::synchronizeUserAccess);
        if (campusGateway instanceof MockCampusGateway mockGateway) {
            restoreAdminManagedResources(mockGateway);
        }
    }

    private void upsertVenue(CampusVenue venue) {
        jdbcTemplate.update(
                """
                INSERT INTO resource_catalog (
                    resource_key, resource_type, resource_code, name, location,
                    capacity, opening_time, closing_time,
                    physical_quantity, maintenance_count, image_url, active, updated_at
                ) VALUES (?, 'VENUE', ?, ?, ?, ?, ?, ?, 1, 0, ?, TRUE, CURRENT_TIMESTAMP)
                ON CONFLICT (resource_key) DO UPDATE SET
                    name = EXCLUDED.name,
                    location = EXCLUDED.location,
                    capacity = EXCLUDED.capacity,
                    opening_time = EXCLUDED.opening_time,
                    closing_time = EXCLUDED.closing_time,
                    image_url = EXCLUDED.image_url,
                    active = TRUE,
                    updated_at = CURRENT_TIMESTAMP
                WHERE resource_catalog.admin_managed = FALSE
                """,
                ResourceType.VENUE.name() + ":" + venue.code(),
                venue.code(),
                venue.name(),
                venue.building(),
                venue.capacity(),
                Time.valueOf(venue.openingTime() + ":00"),
                Time.valueOf(venue.closingTime() + ":00"),
                imageResolver.forVenue(venue.code())
        );
    }

    private void upsertEquipment(CampusEquipment equipment) {
        jdbcTemplate.update(
                """
                INSERT INTO resource_catalog (
                    resource_key, resource_type, resource_code, name, location,
                    physical_quantity, maintenance_count, image_url, active, updated_at
                ) VALUES (?, 'EQUIPMENT', ?, ?, '现代教育技术中心', ?, ?, ?, TRUE, CURRENT_TIMESTAMP)
                ON CONFLICT (resource_key) DO UPDATE SET
                    name = EXCLUDED.name,
                    physical_quantity = EXCLUDED.physical_quantity,
                    maintenance_count = EXCLUDED.maintenance_count,
                    image_url = EXCLUDED.image_url,
                    active = TRUE,
                    updated_at = CURRENT_TIMESTAMP
                WHERE resource_catalog.admin_managed = FALSE
                """,
                ResourceType.EQUIPMENT.name() + ":" + equipment.code(),
                equipment.code(),
                equipment.name(),
                equipment.inventory(),
                equipment.maintenanceCount(),
                imageResolver.forEquipment(equipment.code())
        );
    }

    private void synchronizeUserAccess(CampusUser user) {
        jdbcTemplate.update(
                """
                INSERT INTO campus_user_projection (
                    user_id, display_name, department, role, active, last_synced_at
                ) VALUES (?, ?, ?, ?, TRUE, CURRENT_TIMESTAMP)
                ON CONFLICT (user_id) DO UPDATE SET
                    display_name = EXCLUDED.display_name,
                    department = EXCLUDED.department,
                    role = CASE WHEN campus_user_projection.scopes_configured
                                THEN campus_user_projection.role ELSE EXCLUDED.role END,
                    last_synced_at = CURRENT_TIMESTAMP
                """,
                user.id(),
                user.name(),
                user.department(),
                user.role().name()
        );

        Boolean scopesConfigured = jdbcTemplate.queryForObject(
                """
                SELECT scopes_configured
                FROM campus_user_projection
                WHERE user_id = ?
                """,
                Boolean.class,
                user.id()
        );
        if (!Boolean.TRUE.equals(scopesConfigured)) {
            // V4 seeds the primary role only. Complete the local roster without replacing manual assignments.
            for (var role : user.roles()) {
                jdbcTemplate.update("""
                        INSERT INTO campus_user_role (user_id, role)
                        VALUES (?, ?) ON CONFLICT DO NOTHING
                        """, user.id(), role.name());
            }
            for (String resourceKey : expandManagedKeys(user)) {
                String permission = user.hasRole(com.activityreservation.domain.ActorRole.VENUE_APPROVER)
                        && !user.hasRole(com.activityreservation.domain.ActorRole.EQUIPMENT_ADMIN)
                        ? "APPROVE"
                        : "MANAGE";
                jdbcTemplate.update(
                        """
                        INSERT INTO campus_user_resource_scope (
                            id, user_id, resource_key, permission
                        ) VALUES (?, ?, ?, ?)
                        ON CONFLICT (user_id, resource_key, permission) DO NOTHING
                        """,
                        stableId("scope:" + user.id() + ":" + resourceKey + ":" + permission),
                        user.id(),
                        resourceKey,
                        permission
                );
            }
        }

        if (user.hasRole(com.activityreservation.domain.ActorRole.SYSTEM_ADMIN)) {
            return;
        }
        jdbcTemplate.update(
                "DELETE FROM campus_door_permission WHERE user_id = ?",
                user.id()
        );
        for (CampusVenue venue : campusGateway.venues()) {
            jdbcTemplate.update(
                    """
                    INSERT INTO campus_door_permission (
                        id, user_id, venue_resource_key
                    ) VALUES (?, ?, ?)
                    """,
                    stableId("door:" + user.id() + ":" + venue.code()),
                    user.id(),
                    ResourceType.VENUE.name() + ":" + venue.code()
            );
        }
    }

    private List<String> expandManagedKeys(CampusUser user) {
        if (user.managedResourceKeys().contains("*")) {
            return catalogKeys(null);
        }
        if (user.managedResourceKeys().contains("VENUE:*")) {
            return catalogKeys("VENUE");
        }
        if (user.managedResourceKeys().contains("EQUIPMENT:*")) {
            return catalogKeys("EQUIPMENT");
        }
        return user.managedResourceKeys();
    }

    private List<String> catalogKeys(String type) {
        if (type == null) {
            return jdbcTemplate.queryForList(
                    "SELECT resource_key FROM resource_catalog ORDER BY resource_key",
                    String.class
            );
        }
        return jdbcTemplate.queryForList(
                "SELECT resource_key FROM resource_catalog WHERE resource_type = ? ORDER BY resource_key",
                String.class,
                type
        );
    }

    private UUID stableId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private void restoreAdminManagedResources(MockCampusGateway mockGateway) {
        jdbcTemplate.query(
                """
                SELECT resource_type, resource_code, name, location,
                       capacity, opening_time, closing_time,
                       physical_quantity, maintenance_count
                FROM resource_catalog
                WHERE admin_managed = TRUE
                """,
                resultSet -> {
                    String type = resultSet.getString("resource_type");
                    String code = resultSet.getString("resource_code");
                    String name = resultSet.getString("name");
                    if ("VENUE".equals(type)) {
                        Time opening = resultSet.getTime("opening_time");
                        Time closing = resultSet.getTime("closing_time");
                        boolean doorEnabled = tryBaseVenue(code) != null
                                && tryBaseVenue(code).doorEnabled();
                        mockGateway.upsertVenue(new CampusVenue(
                                code,
                                name,
                                resultSet.getString("location"),
                                resultSet.getInt("capacity"),
                                opening == null ? "08:00" : opening.toLocalTime().toString(),
                                closing == null ? "22:00" : closing.toLocalTime().toString(),
                                doorEnabled
                        ));
                    } else {
                        mockGateway.upsertEquipment(new CampusEquipment(
                                code,
                                name,
                                resultSet.getInt("physical_quantity"),
                                resultSet.getInt("maintenance_count")
                        ));
                    }
                }
        );
    }

    private CampusVenue tryBaseVenue(String code) {
        return campusGateway.venues().stream()
                .filter(item -> item.code().equals(code))
                .findFirst()
                .orElse(null);
    }
}
