package com.activityreservation.audit;

import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.ApprovalStatus;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public final class AuditDtos {

    private AuditDtos() {
    }

    public record StatusHistoryView(
            UUID id,
            UUID applicationId,
            String applicationTitle,
            ApplicationStatus fromStatus,
            ApplicationStatus toStatus,
            String actorId,
            String actorName,
            String reason,
            Instant occurredAt
    ) {
    }

    public record ApprovalHistoryView(
            UUID id,
            UUID approvalTaskId,
            UUID applicationId,
            String applicationTitle,
            String resourceKey,
            int revision,
            ApprovalStatus status,
            String decidedBy,
            String decidedByName,
            String reason,
            int payloadVersion,
            Instant decidedAt,
            Instant recordedAt,
            String recordType, String basis
    ) {
    }

    public record OperationAuditView(
            long id,
            String actorId,
            String actorName,
            String action,
            String aggregateType,
            UUID aggregateId,
            JsonNode beforeState,
            JsonNode afterState,
            JsonNode metadata,
            Instant createdAt
    ) {
    }
}
