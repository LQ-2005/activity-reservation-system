package com.academy.activity.approval;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ApprovalDecisionRequest(
        @NotNull ApprovalStatus decision,
        @Size(max = 500) String comment
) {
}

