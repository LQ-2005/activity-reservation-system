package com.activityreservation.commitment;

import com.activityreservation.domain.CommitmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ResourceAllocationRepository extends JpaRepository<ResourceAllocationEntity, UUID> {

    @Query("""
            select a from ResourceAllocationEntity a
            join a.commitment c
            where c.status = :commitmentStatus
              and a.resourceKey = :resourceKey
              and a.startsAt < :endsAt
              and a.endsAt > :startsAt
            """)
    List<ResourceAllocationEntity> findOverlaps(
            @Param("resourceKey") String resourceKey,
            @Param("startsAt") LocalDateTime startsAt,
            @Param("endsAt") LocalDateTime endsAt,
            @Param("commitmentStatus") CommitmentStatus commitmentStatus
    );

    @Query("""
            select a from ResourceAllocationEntity a
            join a.commitment c
            where c.status = :commitmentStatus
              and c.applicationId <> :excludedApplicationId
              and a.resourceKey = :resourceKey
              and a.startsAt < :endsAt
              and a.endsAt > :startsAt
            """)
    List<ResourceAllocationEntity> findOverlapsExcluding(
            @Param("resourceKey") String resourceKey,
            @Param("startsAt") LocalDateTime startsAt,
            @Param("endsAt") LocalDateTime endsAt,
            @Param("commitmentStatus") CommitmentStatus commitmentStatus,
            @Param("excludedApplicationId") UUID excludedApplicationId
    );

    @Query("""
            select a.resourceKey, sum(a.quantity)
            from ResourceAllocationEntity a
            join a.commitment c
            where c.status = :commitmentStatus
              and a.resourceKey in :resourceKeys
              and a.startsAt < :endsAt
              and a.endsAt > :startsAt
            group by a.resourceKey
            """)
    List<Object[]> sumOverlaps(
            @Param("resourceKeys") Collection<String> resourceKeys,
            @Param("startsAt") LocalDateTime startsAt,
            @Param("endsAt") LocalDateTime endsAt,
            @Param("commitmentStatus") CommitmentStatus commitmentStatus
    );

    @Query("""
            select a.resourceKey, sum(a.quantity)
            from ResourceAllocationEntity a
            join a.commitment c
            where c.status = :commitmentStatus
              and c.applicationId <> :excludedApplicationId
              and a.resourceKey in :resourceKeys
              and a.startsAt < :endsAt
              and a.endsAt > :startsAt
            group by a.resourceKey
            """)
    List<Object[]> sumOverlapsExcluding(
            @Param("resourceKeys") Collection<String> resourceKeys,
            @Param("startsAt") LocalDateTime startsAt,
            @Param("endsAt") LocalDateTime endsAt,
            @Param("commitmentStatus") CommitmentStatus commitmentStatus,
            @Param("excludedApplicationId") UUID excludedApplicationId
    );
}
