package com.academy.activity.approval;

import com.academy.activity.activity.ActivityStatus;

public record ApprovalDecisionResponse(
        ApprovalResponse task,
        ActivityStatus applicationStatus
) {
}

