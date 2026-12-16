package com.activityreservation;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.approval.ApprovalTaskRepository;
import com.activityreservation.campus.CampusVenue;
import com.activityreservation.campus.MockCampusGateway;
import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.DecisionType;
import com.activityreservation.domain.ResourceType;
import com.activityreservation.operations.FieldOperationsDtos;
import com.activityreservation.operations.FieldOperationsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@Import(FieldOperationsIntegrationTest.FixedClockConfig.class)
class FieldOperationsIntegrationTest {

    @Autowired
    private ActivityWorkflowService workflowService;

    @Autowired
    private ApprovalTaskRepository taskRepository;

    @Autowired
    private FieldOperationsService fieldOperationsService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockCampusGateway campusGateway;

    @Autowired
    private Clock clock;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedTestClock() {
            ZoneId zone = ZoneId.systemDefault();
            return Clock.fixed(
                    LocalDate.now(zone).plusDays(2).atTime(10, 0)
                            .atZone(zone)
                            .toInstant(),
                    zone
            );
        }
    }

    @BeforeEach
    void useOpenAllDayTestVenues() {
        campusGateway.upsertVenue(new CampusVenue(
                "B101",
                "B101 普通教室",
                "B 教学楼",
                48,
                "00:00",
                "23:59",
                true
        ));
        campusGateway.upsertVenue(new CampusVenue(
                "A202",
                "A202 智慧教室",
                "A 教学楼",
                48,
                "00:00",
                "23:59",
                true
        ));
    }

    @AfterEach
    void restoreVenues() {
        campusGateway.removeVenueOverride("B101");
        campusGateway.removeVenueOverride("A202");
    }

    @Test
    void designatedContactChecksInForOrganizer() {
        var start = LocalDateTime.now(clock).plusMinutes(2);
        var app = workflowService.create("u-student-001",new ActivityDtos.CreateRequest(
                "负责人交接","校内活动",20,start,start.plusHours(1),
                List.of(new ActivityDtos.DemandRequest(ResourceType.VENUE,"B101",1)),
                new ActivityDtos.Scenario(ActivityDtos.ActivityType.LECTURE,ActivityDtos.OpenScope.INTERNAL,
                    ActivityDtos.RiskLevel.LOW,"社团成员","u-equipment-admin-001")));
        var task = workflowService.submit("u-student-001",app.id()).approvalTasks().get(0);
        workflowService.decide("u-venue-approver-001",task.id(),new ActivityDtos.DecisionRequest(DecisionType.APPROVE,"通过"));
        var result = fieldOperationsService.checkIn("u-equipment-admin-001",app.id(),
                new FieldOperationsDtos.CheckInRequest(18,"已到场"));
        assertThat(result.application().status()).isEqualTo(ApplicationStatus.IN_PROGRESS);
        assertThat(dbCheckInActor(app.id())).isEqualTo("u-equipment-admin-001");
    }

    private String dbCheckInActor(java.util.UUID id) {
        return jdbcTemplate.queryForObject("SELECT checked_in_by FROM check_in_record WHERE application_id=?",String.class,id);
    }

    @Test
    void completesCheckInLoanReturnAndActivityClosure() {
        LocalDateTime startsAt = LocalDateTime.now(clock).plusMinutes(2).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        "现场执行集成测试",
                        "验证签到、借出、归还和活动完成。",
                        30,
                        startsAt,
                        startsAt.plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, "B101", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "speaker", 1)
                        )
                )
        );
        workflowService.submit("u-student-001", application.id());
        for (ApprovalTaskEntity task : taskRepository.findByApplicationIdOrderByCreatedAtAsc(application.id())) {
            String actorId = task.getRequiredRole().name().equals("VENUE_APPROVER")
                    ? "u-venue-approver-001"
                    : "u-equipment-admin-001";
            workflowService.decide(
                    actorId,
                    task.getId(),
                    new ActivityDtos.DecisionRequest(DecisionType.APPROVE, "通过")
            );
        }

        FieldOperationsDtos.FieldActivityView checkedIn = fieldOperationsService.checkIn(
                "u-student-001",
                application.id(),
                new FieldOperationsDtos.CheckInRequest(28, "现场准备完成")
        );
        assertThat(checkedIn.application().status()).isEqualTo(ApplicationStatus.IN_PROGRESS);
        assertThat(checkedIn.checkIn()).isNotNull();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM check_in_record WHERE application_id = ?",
                Integer.class,
                application.id()
        )).isEqualTo(1);

        FieldOperationsDtos.EquipmentGroupView equipment = checkedIn.equipment().get(0);
        FieldOperationsDtos.AssetView asset = equipment.assets().stream()
                .filter(item -> "AVAILABLE".equals(item.state()))
                .findFirst()
                .orElseThrow();
        FieldOperationsDtos.FieldActivityView checkedOut = fieldOperationsService.checkout(
                "u-equipment-admin-001",
                application.id(),
                new FieldOperationsDtos.CheckoutRequest(
                        List.of(asset.id()),
                        LocalDateTime.now(clock).plusHours(3),
                        "活动使用"
                )
        );
        FieldOperationsDtos.LoanView loan = checkedOut.loans().stream()
                .filter(item -> "CHECKED_OUT".equals(item.status()))
                .findFirst()
                .orElseThrow();

        assertThat(checkedIn.dueAt()).isEqualTo(startsAt.plusHours(2).plusMinutes(30));
        assertThat(loan.dueAt()).isEqualTo(checkedIn.dueAt().atZone(clock.getZone()).toInstant());
        FieldOperationsDtos.ReturnResult returned = fieldOperationsService.returnLoan(
                "u-equipment-admin-001",
                loan.id(),
                new FieldOperationsDtos.ReturnRequest(
                        FieldOperationsDtos.ReturnCondition.GOOD,
                        null
                )
        );
        assertThat(returned.activity().application().status()).isEqualTo(ApplicationStatus.COMPLETED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT state FROM equipment_asset WHERE id = ?",
                String.class,
                asset.id()
        )).isEqualTo("AVAILABLE");
    }

    @Test
    void rejectsCheckoutUntilEveryRequestedEquipmentQuantityIsSelected() {
        LocalDateTime startsAt = LocalDateTime.now(clock).plusMinutes(3).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        "设备完整借出校验",
                        "所有申请设备必须一次完整选择后才能借出。",
                        30,
                        startsAt,
                        startsAt.plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, "A202", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "projector", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "speaker", 1)
                        )
                )
        );
        workflowService.submit("u-student-001", application.id());
        for (ApprovalTaskEntity task : taskRepository.findByApplicationIdOrderByCreatedAtAsc(application.id())) {
            String actorId = task.getRequiredRole().name().equals("VENUE_APPROVER")
                    ? "u-venue-approver-001"
                    : "u-equipment-admin-001";
            workflowService.decide(
                    actorId,
                    task.getId(),
                    new ActivityDtos.DecisionRequest(DecisionType.APPROVE, "通过")
            );
        }
        FieldOperationsDtos.FieldActivityView checkedIn = fieldOperationsService.checkIn(
                "u-student-001",
                application.id(),
                new FieldOperationsDtos.CheckInRequest(25, null)
        );
        FieldOperationsDtos.EquipmentGroupView speaker = checkedIn.equipment().stream()
                .filter(group -> "EQUIPMENT:speaker".equals(group.resourceKey()))
                .findFirst()
                .orElseThrow();
        FieldOperationsDtos.AssetView speakerAsset = speaker.assets().stream()
                .filter(asset -> "AVAILABLE".equals(asset.state()))
                .findFirst()
                .orElseThrow();

        assertThatThrownBy(() -> fieldOperationsService.checkout(
                "u-equipment-admin-001",
                application.id(),
                new FieldOperationsDtos.CheckoutRequest(
                        List.of(speakerAsset.id()),
                        LocalDateTime.now(clock).plusHours(3),
                        null
                )
        )).hasMessageContaining("请按申请数量完成全部设备选择");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM equipment_loan WHERE application_id = ?",
                Integer.class,
                application.id()
        )).isZero();
    }
}
