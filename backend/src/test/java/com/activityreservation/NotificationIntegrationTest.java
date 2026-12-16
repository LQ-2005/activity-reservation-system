package com.activityreservation;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.approval.ApprovalTaskRepository;
import com.activityreservation.domain.DecisionType;
import com.activityreservation.domain.ResourceType;
import com.activityreservation.notification.NotificationDtos;
import com.activityreservation.notification.NotificationDispatchService;
import com.activityreservation.notification.UserNotificationService;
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
class NotificationIntegrationTest {

    @Autowired
    private ActivityWorkflowService workflowService;

    @Autowired
    private ApprovalTaskRepository taskRepository;

    @Autowired
    private NotificationDispatchService dispatchService;

    @Autowired
    private UserNotificationService notificationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void dispatchesOutboxOnceAndSupportsInAppReadState() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(78)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        "通知投递测试",
                        "验证 outbox 可靠投递和站内通知。",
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

        Integer pendingBefore = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM notification_outbox
                WHERE aggregate_id = ? AND status = 'PENDING'
                """,
                Integer.class,
                application.id()
        );
        assertThat(pendingBefore).isEqualTo(3);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM user_notification WHERE related_application_id = ?",
                Integer.class,
                application.id()
        )).isZero();

        dispatchService.dispatchPending();
        List<NotificationDtos.NotificationView> delivered = notificationService
                .list("u-student-001")
                .stream()
                .filter(item -> application.id().equals(item.relatedApplicationId()))
                .toList();
        assertThat(delivered).hasSize(3);
        assertThat(delivered)
                .extracting(NotificationDtos.NotificationView::title)
                .contains("活动申请已提交", "单项审批已通过", "活动已确认");

        dispatchService.dispatchPending();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM user_notification WHERE related_application_id = ?",
                Integer.class,
                application.id()
        )).isEqualTo(3);

        notificationService.markRead("u-student-001", delivered.get(0).id());
        assertThat(notificationService.list("u-student-001")
                .stream()
                .filter(item -> item.id().equals(delivered.get(0).id()))
                .findFirst()
                .orElseThrow()
                .read()).isTrue();
        notificationService.markAllRead("u-student-001");
        assertThat(notificationService.unreadCount("u-student-001")).isZero();
    }
}
