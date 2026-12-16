package com.activityreservation;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.admin.AdminDtos;
import com.activityreservation.admin.AdminService;
import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.approval.ApprovalTaskRepository;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.domain.DecisionType;
import com.activityreservation.domain.ResourceType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RuleSnapshotIntegrationTest {

    @Autowired
    private AdminService adminService;

    @Autowired
    private BookingRuleService bookingRuleService;

    @Autowired
    private ActivityWorkflowService workflowService;

    @Autowired
    private ApprovalTaskRepository taskRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void perResourceRuleIsCapturedInSnapshotAndNotChangedByLaterRuleUpdates() {
        AdminDtos.RuleView venueRule = adminService.updateRules(
                "u-admin-001",
                "VENUE:A202",
                new AdminDtos.RuleUpdateRequest(120, 30, 15, 30, 10, 5, 0, 90)
        );
        assertThat(venueRule.rule().resourceKey()).isEqualTo("VENUE:A202");
        assertThat(venueRule.rule().setupBufferMinutes()).isEqualTo(10);

        LocalDateTime startsAt = LocalDateTime.now().plusDays(82)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        "资源规则快照测试",
                        "验证提交时规则快照不会随后续规则修改而变化。",
                        30,
                        startsAt,
                        startsAt.plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, "A202", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "speaker", 1)
                        )
                )
        );
        workflowService.submit("u-student-001", application.id());
        adminService.updateRules(
                "u-admin-001",
                "VENUE:A202",
                new AdminDtos.RuleUpdateRequest(120, 30, 15, 30, 40, 20, 0, 90)
        );
        assertThat(bookingRuleService.currentForResource("VENUE:A202")
                .setupBufferMinutes()).isEqualTo(40);
        assertThat(bookingRuleService
                .ruleForApplicationResource(application.id(), "VENUE:A202")
                .setupBufferMinutes()).isEqualTo(10);

        for (ApprovalTaskEntity task : taskRepository
                .findByApplicationIdOrderByCreatedAtAsc(application.id())) {
            String actorId = task.getRequiredRole().name().equals("VENUE_APPROVER")
                    ? "u-venue-approver-001"
                    : "u-equipment-admin-001";
            workflowService.decide(
                    actorId,
                    task.getId(),
                    new ActivityDtos.DecisionRequest(DecisionType.APPROVE, "通过")
            );
        }
        LocalDateTime allocatedStart = jdbcTemplate.queryForObject(
                """
                SELECT ra.starts_at
                FROM resource_allocations ra
                JOIN resource_commitments rc ON rc.id = ra.commitment_id
                WHERE rc.application_id = ?
                  AND rc.status = 'ACTIVE'
                  AND ra.resource_key = 'VENUE:A202'
                """,
                LocalDateTime.class,
                application.id()
        );
        assertThat(allocatedStart).isEqualTo(startsAt.minusMinutes(10));
    }
}
