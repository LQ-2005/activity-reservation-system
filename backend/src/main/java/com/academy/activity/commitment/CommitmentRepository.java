package com.academy.activity.commitment;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommitmentRepository extends JpaRepository<ReservationCommitment, UUID> {

    Optional<ReservationCommitment> findByRequestId(String requestId);

    Optional<ReservationCommitment> findByApplicationIdAndStatus(
            UUID applicationId,
            CommitmentStatus status
    );

    @Query("""
            select count(c)
            from ReservationCommitment c
            where c.resourceId = :resourceId
              and c.status = :status
              and c.startAt < :endAt
              and c.endAt > :startAt
            """)
    long countOverlaps(
            @Param("resourceId") String resourceId,
            @Param("status") CommitmentStatus status,
            @Param("startAt") Instant startAt,
            @Param("endAt") Instant endAt
    );
}

