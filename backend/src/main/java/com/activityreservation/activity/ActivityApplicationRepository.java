package com.activityreservation.activity;

import jakarta.persistence.LockModeType;
import com.activityreservation.domain.ApplicationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.LocalDateTime;

public interface ActivityApplicationRepository extends JpaRepository<ActivityApplicationEntity, UUID> {

    List<ActivityApplicationEntity> findByOwnerIdOrderByCreatedAtDesc(String ownerId);

    List<ActivityApplicationEntity> findByOnsiteIdAndStatusInOrderByStartsAtAsc(
            String ownerId,
            List<ApplicationStatus> statuses
    );

    List<ActivityApplicationEntity> findAllByOrderByCreatedAtDesc();

    List<ActivityApplicationEntity> findByStatusInOrderByStartsAtAsc(List<ApplicationStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from ActivityApplicationEntity a where a.id = :id")
    Optional<ActivityApplicationEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = """
            SELECT a.id
            FROM activity_applications a
            WHERE a.status = 'CONFIRMED'
              AND a.starts_at < :cutoff
              AND NOT EXISTS (
                  SELECT 1
                  FROM check_in_record c
                  WHERE c.application_id = a.id
              )
            ORDER BY a.starts_at
            """, nativeQuery = true)
    List<UUID> findNoShowCandidateIds(@Param("cutoff") LocalDateTime cutoff);
}
