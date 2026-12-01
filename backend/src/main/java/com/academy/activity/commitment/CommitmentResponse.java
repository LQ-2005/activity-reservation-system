package com.academy.activity.commitment;

import java.time.Instant;
import java.util.UUID;

public record CommitmentResponse(
        UUID id,
        UUID applicationId,
        String resourceId,
        Instant startAt,
        Instant endAt,
        String requestId,
        CommitmentStatus status,
        Instant confirmedAt
) {
    public static CommitmentResponse from(ReservationCommitment commitment) {
        return new CommitmentResponse(
                commitment.getId(),
                commitment.getApplicationId(),
                commitment.getResourceId(),
                commitment.getStartAt(),
                commitment.getEndAt(),
                commitment.getRequestId(),
                commitment.getStatus(),
                commitment.getConfirmedAt()
        );
    }
}

