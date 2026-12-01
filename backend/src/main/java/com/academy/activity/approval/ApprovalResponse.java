package com.academy.activity.approval;

import java.time.Instant;
import java.util.UUID;

public record ApprovalResponse(
        UUID id,
        UUID applicationId,
        String approvalType,
        String assigneeRole,
        ApprovalStatus status,
        String comment,
        Instant createdAt,
        Instant decidedAt
) {
    public static ApprovalResponse from(ApprovalTask task) {
        return new ApprovalResponse(
                task.getId(),
                task.getApplicationId(),
                task.getApprovalType(),
                task.getAssigneeRole(),
                task.getStatus(),
                task.getComment(),
                task.getCreatedAt(),
                task.getDecidedAt()
        );
    }
}

