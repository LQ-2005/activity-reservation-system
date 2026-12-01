package com.academy.activity.agent;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AgentPlanRequest(
        @NotBlank @Size(max = 1000) String description
) {
}

