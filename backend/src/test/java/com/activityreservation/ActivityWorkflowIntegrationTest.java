package com.activityreservation;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.approval.ApprovalTaskRepository;
import com.activityreservation.catalog.ResourceCatalogDtos;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.commitment.ResourceCommitmentRepository;
import com.activityreservation.domain.ApplicationStatus;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ActivityWorkflowIntegrationTest {

    @Autowired
    private ActivityWorkflowService workflowService;

    @Autowired
    private ApprovalTaskRepository taskRepository;

    @Autowired
    private ResourceCommitmentRepository commitmentRepository;

    @Autowired
    private ResourceCatalogService resourceCatalogService;

    @Test
    void completesApprovalAndCreatesSingleResourceCommitment() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(20)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        "集成测试活动",
                        "验证场地与设备分角色审批和整单确认。",
                        50,
                        startsAt,
                        startsAt.plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, "A201", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "projector", 1)
                        )
                )
        );

        ActivityDtos.ApplicationView submitted = workflowService.submit(
                "u-student-001",
                application.id()
        );
        assertThat(submitted.status()).isEqualTo(ApplicationStatus.PENDING_APPROVAL);

        List<ApprovalTaskEntity> tasks = taskRepository.findByApplicationIdOrderByCreatedAtAsc(application.id());
        assertThat(tasks).hasSize(2);

        for (ApprovalTaskEntity task : tasks) {
            String actorId = task.getRequiredRole().name().equals("VENUE_APPROVER")
                    ? "u-venue-approver-001"
                    : "u-equipment-admin-001";
            workflowService.decide(
                    actorId,
                    task.getId(),
                    new ActivityDtos.DecisionRequest(DecisionType.APPROVE, "符合使用规则")
            );
        }

        ActivityDtos.ApplicationView confirmed = workflowService.mine("u-student-001")
                .stream()
                .filter(item -> item.id().equals(application.id()))
                .findFirst()
                .orElseThrow();
        assertThat(confirmed.status()).isEqualTo(ApplicationStatus.CONFIRMED);
        assertThat(confirmed.commitmentId()).isNotNull();
        assertThat(commitmentRepository.existsByApplicationIdAndStatus(
                application.id(),
                com.activityreservation.domain.CommitmentStatus.ACTIVE
        )).isTrue();
    }

    @Test
    void rejectsOverlappingVenueApplicationDuringPrecheck() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(30)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.CreateRequest request = new ActivityDtos.CreateRequest(
                "冲突测试活动",
                "两个活动争用同一场地。",
                30,
                startsAt,
                startsAt.plusHours(1),
                List.of(new ActivityDtos.DemandRequest(ResourceType.VENUE, "A201", 1))
        );

        ActivityDtos.ApplicationView first = workflowService.create("u-student-001", request);
        workflowService.submit("u-student-001", first.id());
        ApprovalTaskEntity venueTask = taskRepository
                .findByApplicationIdOrderByCreatedAtAsc(first.id())
                .get(0);
        workflowService.decide(
                "u-venue-approver-001",
                venueTask.getId(),
                new ActivityDtos.DecisionRequest(DecisionType.APPROVE, "通过")
        );

        assertThatThrownBy(() -> workflowService.create("u-student-001", request))
                .hasMessageContaining("已被占用");
    }

    @Test
    void updatesAnExistingDraftApplication() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(40)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView draft = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        "原草稿",
                        "原活动用途",
                        20,
                        startsAt,
                        startsAt.plusHours(1),
                        List.of(new ActivityDtos.DemandRequest(ResourceType.VENUE, "A201", 1))
                )
        );

        ActivityDtos.ApplicationView updated = workflowService.updateDraft(
                "u-student-001",
                draft.id(),
                new ActivityDtos.CreateRequest(
                        "修改后的申请",
                        "更新后的活动用途",
                        35,
                        startsAt.plusDays(1),
                        startsAt.plusDays(1).plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, "B305", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "speaker", 1)
                        )
                )
        );

        assertThat(updated.title()).isEqualTo("修改后的申请");
        assertThat(updated.participantCount()).isEqualTo(35);
        assertThat(updated.status()).isEqualTo(ApplicationStatus.DRAFT);
        assertThat(updated.demands()).hasSize(2);
        assertThat(updated.demands())
                .extracting(ActivityDtos.DemandView::resourceKey)
                .containsExactlyInAnyOrder("VENUE:B305", "EQUIPMENT:speaker");
    }

    @Test
    void marksVenueUnavailableOutsideOpeningHours() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(50)
                .withHour(23)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);
        ResourceCatalogDtos.ResourceView venue = resourceCatalogService
                .resources(startsAt, startsAt.plusMinutes(30))
                .stream()
                .filter(item -> item.key().equals("VENUE:A201"))
                .findFirst()
                .orElseThrow();

        assertThat(venue.availableQuantity()).isZero();
        assertThat(venue.availabilityMessage()).isEqualTo("非开放时段");
    }

    @Test
    void multiRoleManagerCanCreateButCannotApproveOwnApplication() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(55)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-venue-approver-001",
                new ActivityDtos.CreateRequest(
                        "多角色账号创建的活动",
                        "验证创建与审批权限分离",
                        30,
                        startsAt,
                        startsAt.plusHours(1),
                        List.of(new ActivityDtos.DemandRequest(ResourceType.VENUE, "A201", 1))
                )
        );
        workflowService.submit("u-venue-approver-001", application.id());
        ApprovalTaskEntity task = taskRepository
                .findByApplicationIdOrderByCreatedAtAsc(application.id())
                .get(0);

        assertThatThrownBy(() -> workflowService.decide(
                "u-venue-approver-001",
                task.getId(),
                new ActivityDtos.DecisionRequest(DecisionType.APPROVE, "本人批准")
        )).hasMessageContaining("不能审批自己的申请");
    }

    @Test
    void revisesNeedsChangeApplicationAndStartsAFreshApprovalRound() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(70)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        "需要补正的活动",
                        "首次提交后根据审批意见修改。",
                        40,
                        startsAt,
                        startsAt.plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, "A201", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "projector", 1)
                        )
                )
        );
        workflowService.submit("u-student-001", application.id());
        ApprovalTaskEntity venueTask = taskRepository
                .findByApplicationIdOrderByCreatedAtAsc(application.id())
                .stream()
                .filter(task -> task.getRequiredRole().name().equals("VENUE_APPROVER"))
                .findFirst()
                .orElseThrow();
        workflowService.decide(
                "u-venue-approver-001",
                venueTask.getId(),
                new ActivityDtos.DecisionRequest(DecisionType.NEEDS_CHANGE, "请补充更明确的活动用途")
        );

        ActivityDtos.ApplicationView revised = workflowService.updateDraft(
                "u-student-001",
                application.id(),
                new ActivityDtos.CreateRequest(
                        "修改后的活动",
                        "已补充活动流程、参与方式和现场负责人安排。",
                        45,
                        startsAt,
                        startsAt.plusHours(2),
                        List.of(
                                new ActivityDtos.DemandRequest(ResourceType.VENUE, "A201", 1),
                                new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "speaker", 1)
                        )
                )
        );
        assertThat(revised.status()).isEqualTo(ApplicationStatus.DRAFT);

        workflowService.submit("u-student-001", application.id());
        List<ApprovalTaskEntity> freshTasks = taskRepository
                .findByApplicationIdOrderByCreatedAtAsc(application.id())
                .stream()
                .filter(task -> task.getStatus() == com.activityreservation.domain.ApprovalStatus.PENDING)
                .toList();
        assertThat(freshTasks).hasSize(2);
        assertThat(freshTasks)
                .extracting(ApprovalTaskEntity::getPayloadVersion)
                .containsOnly(freshTasks.get(0).getPayloadVersion());

        for (ApprovalTaskEntity task : freshTasks) {
            String actorId = task.getRequiredRole().name().equals("VENUE_APPROVER")
                    ? "u-venue-approver-001"
                    : "u-equipment-admin-001";
            workflowService.decide(
                    actorId,
                    task.getId(),
                    new ActivityDtos.DecisionRequest(DecisionType.APPROVE, "补正内容符合要求")
            );
        }

        ActivityDtos.ApplicationView confirmed = workflowService.mine("u-student-001")
                .stream()
                .filter(item -> item.id().equals(application.id()))
                .findFirst()
                .orElseThrow();
        assertThat(confirmed.status()).isEqualTo(ApplicationStatus.CONFIRMED);
        assertThat(taskRepository.findByApplicationIdOrderByCreatedAtAsc(application.id()))
                .filteredOn(task -> task.getStatus() == com.activityreservation.domain.ApprovalStatus.APPROVED)
                .hasSize(2);
    }

    @Test
    void cancellationInvalidatesPendingApprovalTasks() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(80)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        "待取消活动",
                        "验证取消后审批任务同步失效。",
                        30,
                        startsAt,
                        startsAt.plusHours(1),
                        List.of(new ActivityDtos.DemandRequest(ResourceType.VENUE, "A201", 1))
                )
        );
        workflowService.submit("u-student-001", application.id());
        workflowService.cancel("u-student-001", application.id());

        assertThat(taskRepository.findByApplicationIdOrderByCreatedAtAsc(application.id()))
                .allMatch(task -> task.getStatus() == com.activityreservation.domain.ApprovalStatus.CANCELLED);
        assertThat(workflowService.inbox("u-venue-approver-001"))
                .noneMatch(task -> task.applicationId().equals(application.id()));
    }
}
