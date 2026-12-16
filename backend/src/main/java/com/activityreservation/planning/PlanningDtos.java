package com.activityreservation.planning;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public final class PlanningDtos {

    private PlanningDtos() {
    }

    public record EquipmentRequirement(String code, int quantity) {
    }

    public record CandidateRequest(
            LocalDate date,
            LocalTime startsAt,
            LocalTime endsAt,
            int participants,
            List<EquipmentRequirement> equipment,
            String preferredVenueCode
    ) {
    }

    public record EquipmentAvailability(String code, String name, int requested, int available) {
    }

    public record Candidate(
            String venueKey,
            String venueCode,
            String venueName,
            int capacity,
            boolean doorAccess,
            boolean equipmentFeasible,
            List<EquipmentAvailability> equipment,
            String explanation
    ) {
    }

    public record CandidateResponse(
            String mode,
            String readOnlyNotice,
            List<Candidate> candidates
    ) {
    }
}
