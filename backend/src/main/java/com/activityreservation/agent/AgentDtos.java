package com.activityreservation.agent;

import com.activityreservation.planning.PlanningDtos;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class AgentDtos {

    private AgentDtos() {
    }

    public record PlanRequest(
            UUID sessionId,
            @NotBlank(message = "请输入活动需求")
            @Size(max = 1000, message = "活动需求不能超过 1000 个字符")
            String message
    ) {
    }

    public record ExtractedConditions(
            LocalDate date,
            LocalTime startsAt,
            LocalTime endsAt,
            Integer participants,
            String preferredVenueCode,
            List<PlanningDtos.EquipmentRequirement> equipment
    ) {
    }

    public record CandidateView(
            UUID snapshotId,
            String venueKey,
            String venueCode,
            String venueName,
            int capacity,
            boolean doorAccess,
            boolean equipmentFeasible,
            List<PlanningDtos.EquipmentAvailability> equipment,
            String explanation,
            boolean eligible
    ) {
    }

    public record PlanResponse(
            UUID sessionId,
            String mode,
            boolean complete,
            String reply,
            String notice,
            List<String> questions,
            ExtractedConditions conditions,
            List<CandidateView> candidates,
            List<String> toolsUsed,
            Instant expiresAt,
            Instant candidateExpiresAt
    ) {
    }

    public record ConversationMessage(
            String role,
            String content
    ) {
    }

    public record SelectionResponse(
            String mode,
            ExtractedConditions conditions,
            CandidateView candidate,
            String notice
    ) {
    }
}
