package com.academy.activity.agent;

import java.util.List;

public record AgentPlanResponse(
        String mode,
        String message,
        List<AgentCandidate> candidates,
        List<String> warnings
) {
}

