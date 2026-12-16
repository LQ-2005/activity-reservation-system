package com.activityreservation.commitment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ResourceLockRepository extends JpaRepository<ResourceLockEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from ResourceLockEntity l where l.resourceKey in :resourceKeys order by l.resourceKey")
    List<ResourceLockEntity> lockAll(@Param("resourceKeys") Collection<String> resourceKeys);
}
