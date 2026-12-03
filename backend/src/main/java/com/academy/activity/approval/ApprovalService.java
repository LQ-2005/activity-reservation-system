package com.academy.activity.approval;

import java.util.List;
import java.util.UUID;

import com.academy.activity.activity.ActivityApplication;
import com.academy.activity.activity.ActivityRepository;
import com.academy.activity.activity.ActivityStatus;
import com.academy.activity.common.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApprovalService {

    private final ApprovalTaskRepository taskRepository;
    private final ActivityRepository activityRepository;
    private final ApprovalRuleEngine ruleEngine;

    public ApprovalService(
            ApprovalTaskRepository taskRepository,
            ActivityRepository activityRepository,
            ApprovalRuleEngine ruleEngine
    ) {
        this.taskRepository = taskRepository;
        this.activityRepository = activityRepository;
        this.ruleEngine = ruleEngine;
    }

    @Transactional
    public void createTasksFor(ActivityApplication application) {
        taskRepository.deleteByApplicationId(application.getId());
        ruleEngine.createTasks(application).stream()
                .map(draft -> new ApprovalTask(application, draft.approvalType(), draft.assigneeRole()))
                .forEach(taskRepository::save);
    }

    @Transactional(readOnly = true)
    public List<ApprovalResponse> list(String assigneeRole, ApprovalStatus status) {
        List<ApprovalTask> tasks = status == null
                ? taskRepository.findByAssigneeRoleOrderByCreatedAtDesc(assigneeRole)
                : taskRepository.findByAssigneeRoleAndStatusOrderByCreatedAtDesc(assigneeRole, status);
        return tasks.stream().map(ApprovalResponse::from).toList();
    }

    @Transactional
    public ApprovalDecisionResponse decide(UUID taskId, ApprovalDecisionRequest request) {
        if (request.decision() == ApprovalStatus.PENDING) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST, "INVALID_DECISION", "Decision cannot be PENDING");
        }
        if ((request.decision() == ApprovalStatus.REJECTED
                || request.decision() == ApprovalStatus.NEEDS_INFO)
                && (request.comment() == null || request.comment().isBlank())) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "DECISION_COMMENT_REQUIRED",
                    "A comment is required when rejecting or requesting more information"
            );
        }

        ApprovalTask candidate = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.NOT_FOUND, "APPROVAL_NOT_FOUND", "Approval task not found"));

        ActivityApplication application = activityRepository.findByIdForUpdate(candidate.getApplicationId())
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Activity not found"));
        if (application.getStatus() != ActivityStatus.PENDING_APPROVAL
                && application.getStatus() != ActivityStatus.NEEDS_INFO) {
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "INVALID_ACTIVITY_STATUS",
                    "Approvals can only be decided while the activity is pending"
            );
        }

        ApprovalTask task = taskRepository.findByIdForUpdate(taskId)
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.NOT_FOUND, "APPROVAL_NOT_FOUND", "Approval task not found"));
        if (task.getStatus() != ApprovalStatus.PENDING) {
            throw new BusinessException(
                    HttpStatus.CONFLICT, "APPROVAL_ALREADY_DECIDED", "Approval task is already decided");
        }

        task.decide(request.decision(), request.comment());
        taskRepository.save(task);

        List<ApprovalTask> allTasks = taskRepository.findByApplicationId(application.getId());
        if (allTasks.stream().anyMatch(item -> item.getStatus() == ApprovalStatus.REJECTED)) {
            application.setStatus(ActivityStatus.REJECTED);
        } else if (allTasks.stream().anyMatch(item -> item.getStatus() == ApprovalStatus.NEEDS_INFO)) {
            application.setStatus(ActivityStatus.NEEDS_INFO);
        } else if (allTasks.stream().allMatch(item -> item.getStatus() == ApprovalStatus.APPROVED)) {
            application.setStatus(ActivityStatus.APPROVAL_PASSED);
        } else {
            application.setStatus(ActivityStatus.PENDING_APPROVAL);
        }
        activityRepository.save(application);
        return new ApprovalDecisionResponse(ApprovalResponse.from(task), application.getStatus());
    }
}

