package com.academy.activity.activity;

import java.time.Instant;
import java.util.UUID;

public record ActivityResponse(
        UUID id,
        String title,
        ActivityType activityType,
        String organizerRef,
        Integer participantCount,
        OpenScope openScope,
        RiskLevel riskLevel,
        String venueId,
        boolean requiresEquipment,
        Instant startAt,
        Instant endAt,
        ActivityStatus status,
        String policySnapshot,
        Instant createdAt,
        Instant updatedAt
) {
    public static ActivityResponse from(ActivityApplication application) {
        return new ActivityResponse(
                application.getId(),
                application.getTitle(),
                application.getActivityType(),
                application.getOrganizerRef(),
                application.getParticipantCount(),
                application.getOpenScope(),
                application.getRiskLevel(),
                application.getVenueId(),
                application.isRequiresEquipment(),
                application.getStartAt(),
                application.getEndAt(),
                application.getStatus(),
                application.getPolicySnapshot(),
                application.getCreatedAt(),
                application.getUpdatedAt()
        );
    }
}

