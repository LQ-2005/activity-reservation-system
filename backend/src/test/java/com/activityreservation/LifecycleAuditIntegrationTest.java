package com.activityreservation;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.approval.ApprovalTaskEntity;
import com.activityreservation.approval.ApprovalTaskRepository;
import com.activityreservation.audit.AuditDtos;
import com.activityreservation.audit.AuditService;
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

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class LifecycleAuditIntegrationTest {

    @Autowired
    private ActivityWorkflowService workflowService;

    @Autowired
    private ApprovalTaskRepository taskRepository;

    @Autowired
    private AuditService auditService;

    @Test
    void recordsStatusApprovalAndOperationHistoryAcrossCoreLifecycle() {
        LocalDateTime startsAt = LocalDateTime.now().plusDays(76)
                .withHour(10).withMinute(0).withSecond(0).withNano(0);
        ActivityDtos.ApplicationView application = workflowService.create(
                "u-student-001",
                new ActivityDtos.CreateRequest(
                        "生命周期审计测试",
                        "验证状态、审批和操作历史。",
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
                    new ActivityDtos.DecisionRequest(DecisionType.APPROVE, "同意")
            );
        }

        List<AuditDtos.StatusHistoryView> statusHistory =
                auditService.statusHistory(application.id(), 20);
        assertThat(statusHistory)
                .extracting(AuditDtos.StatusHistoryView::toStatus)
                .contains(
                        ApplicationStatus.DRAFT,
                        ApplicationStatus.PENDING_APPROVAL,
                        ApplicationStatus.CONFIRMED
                );

        List<AuditDtos.ApprovalHistoryView> approvalHistory =
                auditService.approvalHistory(application.id(), 20);
        assertThat(approvalHistory).hasSize(4);
        assertThat(approvalHistory)
                .filteredOn(item -> item.status() == com.activityreservation.domain.ApprovalStatus.PENDING)
                .hasSize(2);
        assertThat(approvalHistory)
                .filteredOn(item -> item.status() == com.activityreservation.domain.ApprovalStatus.APPROVED)
                .hasSize(2);

        List<AuditDtos.OperationAuditView> audit = auditService.operationAudit(
                application.id(),
                null,
                50
        );
        assertThat(audit)
                .extracting(AuditDtos.OperationAuditView::action)
                .contains(
                        "APPLICATION_CREATED",
                        "APPLICATION_SUBMITTED",
                        "APPROVAL_APPROVED",
                        "APPLICATION_CONFIRMED"
                );
    }
}
