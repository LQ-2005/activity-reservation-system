package com.activityreservation.activity;

import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.ApprovalStatus;
import com.activityreservation.domain.DecisionType;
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

public final class ActivityDtos {

    private ActivityDtos() {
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

    public record CreateRequest(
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
            @Valid Scenario scenario
    ) {
        public CreateRequest(String title, String purpose, int participantCount, LocalDateTime startsAt,
                             LocalDateTime endsAt, List<DemandRequest> demands) {
            this(title, purpose, participantCount, startsAt, endsAt, demands, null);
        }
    }

    public enum ActivityType { OTHER, RECRUITMENT, LECTURE, PERFORMANCE, COMPETITION }
    public enum OpenScope { INTERNAL, CAMPUS, PUBLIC }
    public enum RiskLevel { LOW, MEDIUM, HIGH }

    public record Scenario(@NotNull ActivityType activityType, @NotNull OpenScope openScope,
                           @NotNull RiskLevel riskLevel, @NotBlank @Size(max = 120) String expectedAudience,
                           @Size(max = 128) String onsiteId) {
        public static Scenario standard(String owner) {
            return new Scenario(ActivityType.OTHER, OpenScope.INTERNAL, RiskLevel.LOW, "组织成员", owner);
        }
    }

    public record Contact(String id, String name, String department) { }

    public record DemandView(
            UUID id,
            ResourceType resourceType,
            String resourceCode,
            String resourceKey,
            int quantity,
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
    }

    public record TaskView(
            UUID id,
            UUID applicationId,
            String applicationTitle,
            String ownerId,
            String ownerName,
            LocalDateTime activityStartsAt,
            LocalDateTime activityEndsAt,
            String resourceKey,
            ResourceType resourceType,
            int requestedQuantity,
            boolean availabilityOk,
            int availableQuantity,
            String availabilityMessage,
            String requiredRole,
            ApprovalStatus status,
            String decidedBy,
            String reason,
            Instant createdAt,
            Instant decidedAt,
            String basis, Scenario scenario, String organizingUnit, String purpose, int participantCount
    ) {
    }

    public record ApplicationView(
            UUID id,
            String ownerId,
            String ownerName,
            String title,
            String purpose,
            int participantCount,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            ApplicationStatus status,
            long version,
            Instant createdAt,
            List<DemandView> demands,
            List<TaskView> approvalTasks,
            UUID commitmentId,
            Scenario scenario, String organizingUnit, String onsiteName, String conflictReason, String sourceEvidence
    ) {
    }

    public record DecisionRequest(
            @NotNull(message = "审批结论不能为空")
            DecisionType decision,
            @Size(max = 1000, message = "审批意见不能超过 1000 个字符")
            String reason
    ) {
    }
}
