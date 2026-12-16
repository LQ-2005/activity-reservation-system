package com.activityreservation;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.approval.ApprovalTaskRepository;
import com.activityreservation.audit.AuditService;
import com.activityreservation.changemgmt.ChangeDtos;
import com.activityreservation.changemgmt.ChangeWorkflowService;
import com.activityreservation.commitment.ResourceCommitmentEntity;
import com.activityreservation.commitment.ResourceCommitmentRepository;
import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.ApprovalStatus;
import com.activityreservation.domain.ChangeStatus;
import com.activityreservation.domain.CommitmentStatus;
import com.activityreservation.domain.DecisionType;
import com.activityreservation.domain.ResourceType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ActivityChangeIntegrationTest {

    @Autowired
    private ActivityWorkflowService workflowService;

    @Autowired
    private ApprovalTaskRepository taskRepository;

    @Autowired
    private ChangeWorkflowService changeService;

    @Autowired
    private ResourceCommitmentRepository commitmentRepository;

    @Autowired
    private AuditService auditService;

    @Test
    void crossingSafetyThresholdRequiresAdditionalReviewBeforeSwitching() {
        var start = LocalDateTime.now().plusDays(72).withHour(10).withMinute(0).withSecond(0).withNano(0);
        var app = createConfirmed("人数变更","A301","speaker",start);
        var change = changeService.create("u-student-001", app.id(),
                new ChangeDtos.CreateChangeRequest(app.title(), app.purpose(), 120, start, start.plusHours(2),
                        List.of(new ChangeDtos.DemandRequest(ResourceType.VENUE,"A301",1),
                                new ChangeDtos.DemandRequest(ResourceType.EQUIPMENT,"speaker",1)), "扩大规模"));
        var tasks = changeService.inbox("u-admin-001").stream()
                .filter(t -> t.changeRequestId().equals(change.id())).toList();
        assertThat(tasks).extracting(ChangeDtos.ChangeApprovalView::requiredRole)
                .containsExactlyInAnyOrder("VENUE_APPROVER","SAFETY_REVIEWER");
        assertThat(changeService.decide("u-admin-001",tasks.get(0).itemId(),DecisionType.APPROVE,"通过").status())
                .isEqualTo(ChangeStatus.PENDING);
        assertThat(changeService.decide("u-admin-001",tasks.get(1).itemId(),DecisionType.APPROVE,"通过").status())
                .isEqualTo(ChangeStatus.EFFECTIVE);
    }

    @Test
    void switchesConfirmedActivityToNewResourcesOnlyAfterAllChangeApprovals() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(70)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = createConfirmed(
                "变更生效测试",
                "B305",
                "speaker",
                startsAt
        );
        ResourceCommitmentEntity oldCommitment = commitmentRepository
                .findByApplicationIdAndStatus(application.id(), CommitmentStatus.ACTIVE)
                .orElseThrow();
        LocalDateTime newStartsAt = startsAt.plusDays(1);

        ChangeDtos.ChangeRequestView change = changeService.create(
                "u-student-001",
                application.id(),
                new ChangeDtos.CreateChangeRequest(
                        "变更后的活动",
                        "改为 A201 并使用投影仪。",
                        35,
                        newStartsAt,
                        newStartsAt.plusHours(2),
                        List.of(
                                new ChangeDtos.DemandRequest(ResourceType.VENUE, "A201", 1),
                                new ChangeDtos.DemandRequest(ResourceType.EQUIPMENT, "projector", 1)
                        ),
                        "场地调整"
                )
        );
        assertThat(change.status()).isEqualTo(ChangeStatus.PENDING);
        assertThat(commitmentRepository.findById(oldCommitment.getId()).orElseThrow().getStatus())
                .isEqualTo(CommitmentStatus.ACTIVE);
        assertThat(workflowService.mine("u-student-001").stream()
                .filter(item -> item.id().equals(application.id()))
                .findFirst()
                .orElseThrow()
                .startsAt()).isEqualTo(startsAt);

        ChangeDtos.ChangeApprovalView venueItem = changeService.inbox("u-venue-approver-001")
                .stream()
                .filter(item -> item.changeRequestId().equals(change.id()))
                .findFirst()
                .orElseThrow();
        List<ChangeDtos.ChangeApprovalView> equipmentItems = changeService
                .inbox("u-equipment-admin-001")
                .stream()
                .filter(item -> item.changeRequestId().equals(change.id()))
                .toList();
        assertThat(equipmentItems).isNotEmpty();

        changeService.decide(
                "u-venue-approver-001",
                venueItem.itemId(),
                DecisionType.APPROVE,
                "新场地可用"
        );
        ChangeDtos.ChangeRequestView effective = null;
        for (ChangeDtos.ChangeApprovalView item : equipmentItems) {
            effective = changeService.decide(
                    "u-equipment-admin-001",
                    item.itemId(),
                    DecisionType.APPROVE,
                    "设备库存充足"
            );
        }

        assertThat(effective).isNotNull();
        assertThat(effective.status()).isEqualTo(ChangeStatus.EFFECTIVE);
        assertThat(auditService.approvalHistory(application.id(), 50))
                .anyMatch(item -> "CHANGE".equals(item.recordType())
                        && item.status() == ApprovalStatus.APPROVED);
        ActivityDtos.ApplicationView updated = workflowService.mine("u-student-001")
                .stream()
                .filter(item -> item.id().equals(application.id()))
                .findFirst()
                .orElseThrow();
        assertThat(updated.title()).isEqualTo("变更后的活动");
        assertThat(updated.startsAt()).isEqualTo(newStartsAt);
        assertThat(updated.demands())
                .extracting(ActivityDtos.DemandView::resourceKey)
                .containsExactlyInAnyOrder("VENUE:A201", "EQUIPMENT:projector");
        ResourceCommitmentEntity replacement = commitmentRepository
                .findByApplicationIdAndStatus(application.id(), CommitmentStatus.ACTIVE)
                .orElseThrow();
        assertThat(replacement.getId()).isNotEqualTo(oldCommitment.getId());
        assertThat(commitmentRepository.findById(oldCommitment.getId()).orElseThrow().getStatus())
                .isEqualTo(CommitmentStatus.RELEASED);
        assertThat(replacement.getAllocations())
                .extracting(item -> item.getResourceKey())
                .containsExactlyInAnyOrder("VENUE:A201", "EQUIPMENT:projector");
    }

    @Test
    void keepsOriginalBookingWhenFinalChangeValidationFindsConflict() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(72)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = createConfirmed(
                "变更冲突测试",
                "B305",
                "speaker",
                startsAt
        );
        ResourceCommitmentEntity original = commitmentRepository
                .findByApplicationIdAndStatus(application.id(), CommitmentStatus.ACTIVE)
                .orElseThrow();
        ChangeDtos.ChangeRequestView change = changeService.create(
                "u-student-001",
                application.id(),
                new ChangeDtos.CreateChangeRequest(
                        "变更冲突测试",
                        "尝试把场地改为 A201。",
                        30,
                        startsAt,
                        startsAt.plusHours(2),
                        List.of(
                                new ChangeDtos.DemandRequest(ResourceType.VENUE, "A201", 1),
                                new ChangeDtos.DemandRequest(ResourceType.EQUIPMENT, "speaker", 1)
                        ),
                        "更换场地"
                )
        );
        createConfirmed("抢占变更目标场地", "A201", "projector", startsAt);
        ChangeDtos.ChangeApprovalView venueItem = changeService.inbox("u-venue-approver-001")
                .stream()
                .filter(item -> item.changeRequestId().equals(change.id()))
                .findFirst()
                .orElseThrow();

        ChangeDtos.ChangeRequestView failed = changeService.decide(
                "u-venue-approver-001",
                venueItem.itemId(),
                DecisionType.APPROVE,
                "尝试切换"
        );

        assertThat(failed.status()).isEqualTo(ChangeStatus.FAILED);
        ResourceCommitmentEntity stillActive = commitmentRepository
                .findByApplicationIdAndStatus(application.id(), CommitmentStatus.ACTIVE)
                .orElseThrow();
        assertThat(stillActive.getId()).isEqualTo(original.getId());
        ActivityDtos.ApplicationView unchanged = workflowService.mine("u-student-001")
                .stream()
                .filter(item -> item.id().equals(application.id()))
                .findFirst()
                .orElseThrow();
        assertThat(unchanged.demands())
                .extracting(ActivityDtos.DemandView::resourceKey)
                .containsExactlyInAnyOrder("VENUE:B305", "EQUIPMENT:speaker");
    }

    @Test
    void cancellingActivityInvalidatesPendingChangeRequest() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(74)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = createConfirmed(
                "取消活动时的变更",
                "B305",
                "speaker",
                startsAt
        );
        ChangeDtos.ChangeRequestView change = changeService.create(
                "u-student-001",
                application.id(),
                new ChangeDtos.CreateChangeRequest(
                        "取消活动时的变更",
                        "提交变更后取消原活动。",
                        30,
                        startsAt.plusDays(1),
                        startsAt.plusDays(1).plusHours(2),
                        List.of(
                                new ChangeDtos.DemandRequest(ResourceType.VENUE, "A201", 1),
                                new ChangeDtos.DemandRequest(ResourceType.EQUIPMENT, "projector", 1)
                        ),
                        "测试取消联动"
                )
        );

        workflowService.cancel("u-student-001", application.id());

        ChangeDtos.ChangeRequestView cancelled = changeService
                .mine("u-student-001", application.id())
                .stream()
                .filter(item -> item.id().equals(change.id()))
                .findFirst()
                .orElseThrow();
        assertThat(cancelled.status()).isEqualTo(ChangeStatus.FAILED);
        assertThat(changeService.inbox("u-venue-approver-001"))
                .noneMatch(item -> item.changeRequestId().equals(change.id()));
    }

    private ActivityDtos.ApplicationView createConfirmed(
            String title,
            String venueCode,
            String equipmentCode,
            LocalDateTime startsAt
    ) {
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        title,
                        "活动变更集成测试。",
                        30,
                        startsAt,
                        startsAt.plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, venueCode, 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, equipmentCode, 1)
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
        return workflowService.mine("u-student-001").stream()
                .filter(item -> item.id().equals(application.id()))
                .findFirst()
                .orElseThrow();
    }
}
