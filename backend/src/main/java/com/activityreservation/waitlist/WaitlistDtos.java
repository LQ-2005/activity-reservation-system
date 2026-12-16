package com.activityreservation.waitlist;

import com.activityreservation.activity.ActivityDtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class WaitlistDtos {

    private WaitlistDtos() {
    }

    public record CreateWaitlistRequest(
            @NotNull(message = "开始时间不能为空")
            @Future(message = "开始时间必须晚于当前时间")
            LocalDateTime startsAt,
            @NotNull(message = "结束时间不能为空")
            LocalDateTime endsAt,
            @Min(value = 1, message = "参与人数必须大于 0")
            int participantCount,
            @Valid
            @NotEmpty(message = "候补至少需要一项资源需求")
            List<ActivityDtos.DemandRequest> demands
    ) {
    }

    public record CreateDraftRequest(
            @NotBlank(message = "活动名称不能为空")
            @Size(max = 120)
            String title,
            @NotBlank(message = "活动用途不能为空")
            @Size(max = 1000)
            String purpose
    ) {
    }

    public record ResourceNeedView(
            String resourceKey,
            String resourceName,
            int quantity
    ) {
    }

    public record WaitlistView(
            UUID id,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            int participantCount,
            WaitlistStatus status,
            Instant createdAt,
            Instant updatedAt,
            Instant expiresAt,
            UUID matchId,
            String matchStatus,
            Instant matchExpiresAt,
            List<ResourceNeedView> resources
    ) {
    }
}
