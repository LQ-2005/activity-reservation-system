package com.activityreservation.approval;

import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ApprovalStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApprovalTaskRepository extends JpaRepository<ApprovalTaskEntity, UUID> {

    List<ApprovalTaskEntity> findByApplicationIdOrderByCreatedAtAsc(UUID applicationId);

    List<ApprovalTaskEntity> findByApplicationIdAndPayloadVersionOrderByCreatedAtAsc(
            UUID applicationId,
            int payloadVersion
    );

    List<ApprovalTaskEntity> findByRequiredRoleAndStatusOrderByCreatedAtAsc(
            ActorRole requiredRole,
            ApprovalStatus status
    );

    List<ApprovalTaskEntity> findByStatusOrderByCreatedAtAsc(ApprovalStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from ApprovalTaskEntity t where t.id = :id")
    Optional<ApprovalTaskEntity> findByIdForUpdate(@Param("id") UUID id);
}
