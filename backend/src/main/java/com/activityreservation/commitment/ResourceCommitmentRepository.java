package com.activityreservation.commitment;

import com.activityreservation.domain.CommitmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ResourceCommitmentRepository extends JpaRepository<ResourceCommitmentEntity, UUID> {

    Optional<ResourceCommitmentEntity> findByApplicationIdAndStatus(
            UUID applicationId,
            CommitmentStatus status
    );

    boolean existsByApplicationIdAndStatus(UUID applicationId, CommitmentStatus status);
}
