package com.academy.activity.resource;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ResourceRepository extends JpaRepository<ResourceItem, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ResourceItem r where r.id = :id")
    Optional<ResourceItem> findByIdForUpdate(@Param("id") String id);
}

