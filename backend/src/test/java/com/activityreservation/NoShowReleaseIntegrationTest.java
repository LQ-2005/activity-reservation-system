package com.activityreservation;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.approval.ApprovalTaskRepository;
import com.activityreservation.changemgmt.ChangeDtos;
import com.activityreservation.changemgmt.ChangeWorkflowService;
import com.activityreservation.commitment.ResourceCommitmentRepository;
import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.ChangeStatus;
import com.activityreservation.domain.CommitmentStatus;
import com.activityreservation.domain.DecisionType;
import com.activityreservation.domain.ResourceType;
import com.activityreservation.operations.NoShowReleaseService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class NoShowReleaseIntegrationTest {

    @Autowired
    private ActivityWorkflowService workflowService;

    @Autowired
    private ApprovalTaskRepository taskRepository;

    @Autowired
    private ChangeWorkflowService changeService;

    @Autowired
    private ResourceCommitmentRepository commitmentRepository;

    @Autowired
    private NoShowReleaseService noShowReleaseService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void cancelsConfirmedActivityAfterCheckInDeadlineAndRecordsAuditTrail() {
        LocalDateTime startsAt = LocalDateTime.now().minusDays(2)
                .withHour(10)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
        ActivityDtos.ApplicationView application = createConfirmed(
                "未到场自动释放测试",
                "D101",
                startsAt
        );
        LocalDateTime proposedStart = LocalDateTime.now().plusDays(5)
                .withHour(10)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
        ChangeDtos.ChangeRequestView pendingChange = changeService.create(
                "u-student-001",
                application.id(),
                new ChangeDtos.CreateChangeRequest(
                        "未到场自动释放测试",
                        "活动将在未签到后自动释放。",
                        30,
                        proposedStart,
                        proposedStart.plusHours(2),
                        List.of(
                                new ChangeDtos.DemandRequest(ResourceType.VENUE, "A202", 1),
                                new ChangeDtos.DemandRequest(ResourceType.EQUIPMENT, "speaker", 1)
                        ),
                        "测试自动取消联动"
                )
        );

        noShowReleaseService.releaseEligibleActivities();

        ActivityDtos.ApplicationView cancelled = workflowService.mine("u-student-001")
                .stream()
                .filter(item -> item.id().equals(application.id()))
                .findFirst()
                .orElseThrow();
        assertThat(cancelled.status()).isEqualTo(ApplicationStatus.CANCELLED);
        assertThat(commitmentRepository
                .findByApplicationIdAndStatus(application.id(), CommitmentStatus.ACTIVE))
                .isEmpty();
        assertThat(changeService.mine("u-student-001", application.id())
                .stream()
                .filter(item -> item.id().equals(pendingChange.id()))
                .findFirst()
                .orElseThrow()
                .status()).isEqualTo(ChangeStatus.FAILED);
        assertThat(countNoShowHistory(application.id())).isEqualTo(1);
        assertThat(countAuditAction(application.id(), "AUTO_CANCEL_NO_SHOW"))
                .isEqualTo(1);
        assertThat(countOutboxEvent(application.id(), "ACTIVITY_CANCELLED_NO_SHOW"))
                .isEqualTo(1);
    }

    @Test
    void doesNotReleaseActivityThatAlreadyCheckedIn() {
        LocalDateTime startsAt = LocalDateTime.now().minusDays(3)
                .withHour(10)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
        ActivityDtos.ApplicationView application = createConfirmed(
                "已签到活动不自动释放",
                "D201",
                startsAt
        );
        jdbcTemplate.update(
                """
                INSERT INTO check_in_record (
                    id, application_id, venue_resource_key, checked_in_by,
                    attendee_count, door_access_granted
                ) VALUES (?, ?, 'VENUE:D201', 'u-student-001', 20, TRUE)
                """,
                UUID.randomUUID(),
                application.id()
        );

        noShowReleaseService.releaseEligibleActivities();

        assertThat(workflowService.mine("u-student-001")
                .stream()
                .filter(item -> item.id().equals(application.id()))
                .findFirst()
                .orElseThrow()
                .status()).isEqualTo(ApplicationStatus.CONFIRMED);
    }

    private ActivityDtos.ApplicationView createConfirmed(
            String title,
            String venueCode,
            LocalDateTime startsAt
    ) {
        LocalDateTime createdStart = LocalDateTime.now().plusDays(1)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        title,
                        "未到场自动释放集成测试。",
                        30,
                        createdStart,
                        createdStart.plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, venueCode, 1),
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
        jdbcTemplate.update(
                """
                UPDATE activity_applications
                SET starts_at = ?, ends_at = ?
                WHERE id = ?
                """,
                startsAt,
                startsAt.plusHours(2),
                application.id()
        );
        jdbcTemplate.update(
                """
                UPDATE resource_demands
                SET starts_at = ?, ends_at = ?
                WHERE application_id = ?
                """,
                startsAt,
                startsAt.plusHours(2),
                application.id()
        );
        jdbcTemplate.update(
                """
                UPDATE resource_allocations ra
                SET starts_at = ?, ends_at = ?
                FROM resource_commitments rc
                WHERE ra.commitment_id = rc.id
                  AND rc.application_id = ?
                  AND rc.status = 'ACTIVE'
                """,
                startsAt,
                startsAt.plusHours(2),
                application.id()
        );
        entityManager.clear();
        return workflowService.mine("u-student-001").stream()
                .filter(item -> item.id().equals(application.id()))
                .findFirst()
                .orElseThrow();
    }

    private int countNoShowHistory(UUID applicationId) {
        Integer value = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM activity_status_history
                WHERE application_id = ?
                  AND actor_id = 'system:no-show'
                  AND to_status = 'CANCELLED'
                """,
                Integer.class,
                applicationId
        );
        return value == null ? 0 : value;
    }

    private int countAuditAction(UUID applicationId, String action) {
        Integer value = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM operation_audit
                WHERE aggregate_id = ?
                  AND action = ?
                """,
                Integer.class,
                applicationId,
                action
        );
        return value == null ? 0 : value;
    }

    private int countOutboxEvent(UUID applicationId, String eventType) {
        Integer value = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM notification_outbox
                WHERE aggregate_id = ?
                  AND event_type = ?
                """,
                Integer.class,
                applicationId,
                eventType
        );
        return value == null ? 0 : value;
    }
}
