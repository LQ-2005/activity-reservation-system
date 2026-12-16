package com.activityreservation;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.approval.ApprovalTaskRepository;
import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.DecisionType;
import com.activityreservation.domain.ResourceType;
import com.activityreservation.waitlist.WaitlistConversionService;
import com.activityreservation.waitlist.WaitlistDtos;
import com.activityreservation.waitlist.WaitlistService;
import com.activityreservation.waitlist.WaitlistStatus;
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
class WaitlistIntegrationTest {

    @Autowired
    private ActivityWorkflowService workflowService;

    @Autowired
    private ApprovalTaskRepository taskRepository;

    @Autowired
    private WaitlistService waitlistService;

    @Autowired
    private WaitlistConversionService conversionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void matchesWaitlistAfterCancellationAndCreatesNormalDraft() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(80)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView occupying = workflowService.create(
                "u-equipment-admin-001",
                new ActivityDtos.CreateRequest(
                        "占用资源的既有活动",
                        "用于制造候补冲突。",
                        30,
                        startsAt,
                        startsAt.plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, "A202", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "speaker", 1)
                        )
                )
        );
        workflowService.submit("u-equipment-admin-001", occupying.id());
        for (ApprovalTaskEntity task : taskRepository.findByApplicationIdOrderByCreatedAtAsc(occupying.id())) {
            workflowService.decide(
                    "u-admin-001",
                    task.getId(),
                    new ActivityDtos.DecisionRequest(DecisionType.APPROVE, "通过")
            );
        }

        WaitlistDtos.WaitlistView waitlist = waitlistService.create(
                "u-student-001",
                new WaitlistDtos.CreateWaitlistRequest(
                        startsAt,
                        startsAt.plusHours(2),
                        30,
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, "A202", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "speaker", 1)
                        )
                )
        );
        assertThat(waitlist.status()).isEqualTo(WaitlistStatus.WAITING);

        workflowService.cancel("u-equipment-admin-001", occupying.id());

        WaitlistDtos.WaitlistView matched = waitlistService.mine("u-student-001")
                .stream()
                .filter(item -> item.id().equals(waitlist.id()))
                .findFirst()
                .orElseThrow();
        assertThat(matched.status()).isEqualTo(WaitlistStatus.NOTIFIED);
        assertThat(matched.matchStatus()).isEqualTo("NOTIFIED");
        assertThat(jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM notification_outbox
                WHERE aggregate_type = 'WAITLIST_REQUEST'
                  AND aggregate_id = ?
                  AND event_type = 'WAITLIST_MATCHED'
                """,
                Integer.class,
                waitlist.id()
        )).isEqualTo(1);

        ActivityDtos.ApplicationView draft = conversionService.createDraft(
                "u-student-001",
                waitlist.id(),
                new WaitlistDtos.CreateDraftRequest(
                        "候补转正式申请",
                        "使用候补条件创建草稿。"
                )
        );
        assertThat(draft.status()).isEqualTo(ApplicationStatus.DRAFT);
        WaitlistDtos.WaitlistView converted = waitlistService.mine("u-student-001")
                .stream()
                .filter(item -> item.id().equals(waitlist.id()))
                .findFirst()
                .orElseThrow();
        assertThat(converted.status()).isEqualTo(WaitlistStatus.CONVERTED);
        assertThat(converted.matchStatus()).isEqualTo("ACCEPTED");
    }
}
