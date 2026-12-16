package com.activityreservation.domain;

public enum ApplicationStatus {
    DRAFT,
    PENDING_APPROVAL,
    NEEDS_CHANGE,
    CONFLICT_PENDING,
    CONFIRMED,
    IN_PROGRESS,
    COMPLETED,
    REJECTED,
    CANCELLED
}
