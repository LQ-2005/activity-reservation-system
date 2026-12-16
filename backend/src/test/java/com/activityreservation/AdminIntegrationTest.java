package com.activityreservation;

import com.activityreservation.admin.AdminDtos;
import com.activityreservation.admin.AdminService;
import com.activityreservation.auth.AuthRepository;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.campus.MockCampusGateway;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ResourceType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AdminIntegrationTest {

    @Autowired
    private AdminService adminService;

    @Autowired
    private BookingRuleService bookingRuleService;

    @Autowired
    private AuthRepository authRepository;

    @Autowired
    private MockCampusGateway campusGateway;

    @Autowired
    private ResourceCatalogService resourceCatalogService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void providesOverviewCreatesResourceAndUpdatesRulesAndPermissions() {
        AdminDtos.OverviewView overview = adminService.overview();
        assertThat(overview.venueCount()).isGreaterThanOrEqualTo(30);
        assertThat(overview.equipmentTypeCount()).isGreaterThanOrEqualTo(30);
        assertThat(overview.resourceUsage()).isNotEmpty();

        AdminDtos.AdminResourceView created = adminService.saveResource(
                "u-admin-001",
                ResourceType.EQUIPMENT,
                "admin-test-device",
                new AdminDtos.ResourceRequest(
                        ResourceType.EQUIPMENT,
                        "admin-test-device",
                        "管理测试设备",
                        "测试仓库",
                        null,
                        null,
                        null,
                        2,
                        0,
                        null,
                        true
                )
        );
        try {
            assertThat(created.name()).isEqualTo("管理测试设备");
            assertThat(campusGateway.requireEquipment("admin-test-device").inventory())
                    .isEqualTo(2);
            assertThat(jdbcTemplate.queryForObject(
                    """
                    SELECT count(*) FROM equipment_asset
                    WHERE equipment_key = 'EQUIPMENT:admin-test-device'
                    """,
                    Integer.class
            )).isEqualTo(2);

            AdminDtos.AdminResourceView disabled = adminService.saveResource(
                    "u-admin-001",
                    ResourceType.EQUIPMENT,
                    "admin-test-device",
                    new AdminDtos.ResourceRequest(
                            ResourceType.EQUIPMENT,
                            "admin-test-device",
                            "管理测试设备",
                            "测试仓库",
                            null,
                            null,
                            null,
                            2,
                            0,
                            null,
                            false
                    )
            );
            assertThat(disabled.active()).isFalse();
            assertThat(resourceCatalogService.isActive("EQUIPMENT:admin-test-device"))
                    .isFalse();
            assertThat(resourceCatalogService.resources(null, null))
                    .noneMatch(item -> item.key().equals("EQUIPMENT:admin-test-device"));
        } finally {
            campusGateway.removeEquipmentOverride("admin-test-device");
        }

        AdminDtos.AssetAdminView asset = adminService
                .assets("EQUIPMENT:projector", "AVAILABLE")
                .get(0);
        AdminDtos.MaintenanceView maintenance = adminService.createMaintenance(
                "u-admin-001",
                new AdminDtos.CreateMaintenanceRequest(
                        asset.id(),
                        "PREVENTIVE",
                        LocalDateTime.now().minusSeconds(1),
                        LocalDateTime.now().plusHours(1),
                        "测试维护"
                )
        );
        assertThat(maintenance.status()).isEqualTo("IN_PROGRESS");
        assertThat(adminService.assets(null, "MAINTENANCE"))
                .anyMatch(item -> item.id().equals(asset.id()));
        AdminDtos.MaintenanceView completed = adminService.updateMaintenanceStatus(
                "u-admin-001",
                maintenance.id(),
                "COMPLETED"
        );
        assertThat(completed.status()).isEqualTo("COMPLETED");
        assertThat(adminService.assets(null, "AVAILABLE"))
                .anyMatch(item -> item.id().equals(asset.id()));

        int previousVersion = bookingRuleService.current().version();
        AdminDtos.RuleView rule = adminService.updateRules(
                "u-admin-001",
                new AdminDtos.RuleUpdateRequest(90, 20, 10, 25, 10, 10, 30, 120)
        );
        assertThat(rule.rule().version()).isEqualTo(previousVersion + 1);
        assertThat(rule.rule().cancelDeadlineMinutes()).isEqualTo(90);
        assertThat(bookingRuleService.current().checkInOpenMinutesBefore()).isEqualTo(20);

        AdminDtos.UserAdminView updated = adminService.updatePermissions(
                "u-admin-001",
                "u-student-001",
                new AdminDtos.UpdatePermissionsRequest(
                        List.of(ActorRole.ACTIVITY_OWNER, ActorRole.VENUE_APPROVER),
                        false,
                        false,
                        List.of("VENUE:A201"),
                        List.of("EQUIPMENT:speaker")
                )
        );
        assertThat(updated.roles()).contains(ActorRole.VENUE_APPROVER);
        assertThat(updated.allVenues()).isFalse();
        assertThat(updated.venueKeys()).containsExactly("VENUE:A201");
        assertThat(updated.equipmentKeys()).containsExactly("EQUIPMENT:speaker");
        assertThat(authRepository.findUser("u-student-001").orElseThrow().hasRole(
                ActorRole.VENUE_APPROVER
        )).isTrue();
        assertThat(authRepository.findUser("u-student-001").orElseThrow().canManage(
                "VENUE:A201"
        )).isTrue();
        assertThat(authRepository.findUser("u-student-001").orElseThrow().canManage(
                "VENUE:B305"
        )).isFalse();
    }
}
