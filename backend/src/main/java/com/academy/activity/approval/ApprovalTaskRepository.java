package com.academy.activity.approval;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ApprovalTaskRepository extends JpaRepository<ApprovalTask, UUID> {

    List<ApprovalTask> findByApplicationId(UUID applicationId);

    List<ApprovalTask> findByAssigneeRoleOrderByCreatedAtDesc(String assigneeRole);

    List<ApprovalTask> findByAssigneeRoleAndStatusOrderByCreatedAtDesc(
            String assigneeRole,
            ApprovalStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from ApprovalTask t where t.id = :id")
    Optional<ApprovalTask> findByIdForUpdate(@Param("id") UUID id);

    void deleteByApplicationId(UUID applicationId);
}

