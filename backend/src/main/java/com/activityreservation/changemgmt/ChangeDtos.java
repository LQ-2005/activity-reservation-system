package com.activityreservation.changemgmt;

import com.activityreservation.domain.ApprovalStatus;
import com.activityreservation.domain.ChangeStatus;
import com.activityreservation.domain.ResourceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class ChangeDtos {

    private ChangeDtos() {
    }

    public record DemandRequest(
            @NotNull(message = "资源类型不能为空")
            ResourceType resourceType,
            @NotBlank(message = "资源编号不能为空")
            String resourceCode,
            @Positive(message = "资源数量必须大于 0")
            int quantity
    ) {
    }

    public record CreateChangeRequest(
            @NotBlank(message = "活动名称不能为空")
            @Size(max = 120, message = "活动名称不能超过 120 个字符")
            String title,
            @NotBlank(message = "活动用途不能为空")
            @Size(max = 1000, message = "活动用途不能超过 1000 个字符")
            String purpose,
            @Min(value = 1, message = "参与人数必须大于 0")
            int participantCount,
            @NotNull(message = "开始时间不能为空")
            @Future(message = "开始时间必须晚于当前时间")
            LocalDateTime startsAt,
            @NotNull(message = "结束时间不能为空")
            LocalDateTime endsAt,
            @Valid
            @NotEmpty(message = "至少需要一项资源需求")
            List<DemandRequest> demands,
            @Size(max = 1000, message = "变更说明不能超过 1000 个字符")
            String reason
    ) {
    }

    public record ChangeItemView(
            UUID id,
            String itemType,
            String oldResourceKey,
            String newResourceKey,
            String oldResourceName,
            String newResourceName,
            Integer oldQuantity,
            Integer newQuantity,
            LocalDateTime oldStartsAt,
            LocalDateTime oldEndsAt,
            LocalDateTime newStartsAt,
            LocalDateTime newEndsAt,
            ApprovalStatus approvalStatus,
            String requiredRole,
            String decidedBy,
            Instant decidedAt
    ) {
    }

    public record ChangeRequestView(
            UUID id,
            UUID applicationId,
            String applicationTitle,
            String ownerId,
            String ownerName,
            ChangeStatus status,
            String reason,
            String proposedTitle,
            String proposedPurpose,
            int proposedParticipantCount,
            LocalDateTime proposedStartsAt,
            LocalDateTime proposedEndsAt,
            Instant requestedAt,
            Instant decidedAt,
            List<ChangeItemView> items
    ) {
    }

    public record ChangeApprovalView(
            UUID itemId,
            UUID changeRequestId,
            UUID applicationId,
            String applicationTitle,
            String ownerId,
            String ownerName,
            String itemType,
            String resourceKey,
            String requiredRole,
            String oldResourceName,
            String newResourceName,
            Integer oldQuantity,
            Integer newQuantity,
            LocalDateTime oldStartsAt,
            LocalDateTime oldEndsAt,
            LocalDateTime newStartsAt,
            LocalDateTime newEndsAt,
            ApprovalStatus status,
            boolean availabilityOk,
            String availabilityMessage,
            Instant requestedAt
    ) {
    }
}
