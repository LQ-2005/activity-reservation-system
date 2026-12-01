package com.academy.activity.agent;

public record AgentCandidate(
        String venueId,
        Integer venueCapacity,
        boolean equipmentRequired
) {
}

