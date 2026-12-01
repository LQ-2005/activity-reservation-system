package com.academy.activity.activity;

import java.time.Instant;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateActivityRequest(
        @NotBlank @Size(max = 120) String title,
        @NotNull ActivityType activityType,
        @NotBlank String organizerRef,
        @NotNull @Min(1) Integer participantCount,
        @NotNull OpenScope openScope,
        @NotNull RiskLevel riskLevel,
        @NotBlank String venueId,
        boolean requiresEquipment,
        @NotNull @Future Instant startAt,
        @NotNull @Future Instant endAt
) {
}

