package com.academy.activity.activity;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityRepository extends JpaRepository<ActivityApplication, UUID> {

    List<ActivityApplication> findAllByOrderByCreatedAtDesc();
}

