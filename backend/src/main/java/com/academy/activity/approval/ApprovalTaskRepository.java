package com.academy.activity.approval;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ApprovalTaskRepository extends JpaRepository<ApprovalTask, UUID> {

    List<ApprovalTask> findByApplicationId(UUID applicationId);

    List<ApprovalTask> findByAssigneeRoleOrderByCreatedAtDesc(String assigneeRole);

    List<ApprovalTask> findByAssigneeRoleAndStatusOrderByCreatedAtDesc(
            String assigneeRole,
            ApprovalStatus status
    );

    void deleteByApplicationId(UUID applicationId);
}

