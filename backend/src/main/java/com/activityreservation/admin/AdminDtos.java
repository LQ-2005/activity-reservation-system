package com.activityreservation.admin;

import com.activityreservation.booking.BookingRule;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ResourceType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class AdminDtos {

    private AdminDtos() {
    }

    public record OverviewView(
            long venueCount,
            long equipmentTypeCount,
            long pendingMaintenance,
            long monthlyBookings,
            long confirmedActivities,
            long completedActivities,
            long cancelledActivities,
            long openLoans,
            long exceptionalLoans,
            long pendingApprovals,
            List<ResourceUsageView> resourceUsage
    ) {
    }

    public record ResourceUsageView(
            String resourceName,
            String resourceType,
            long bookingCount,
            long allocatedQuantity,
            long loanCount,
            long exceptionCount
    ) {
    }

    public record AdminResourceView(
            String key,
            ResourceType type,
            String code,
            String name,
            String location,
            Integer capacity,
            String openingTime,
            String closingTime,
            int physicalQuantity,
            int maintenanceCount,
            int availableQuantity,
            boolean active,
            String statusLabel,
            String imageUrl,
            Instant nextMaintenanceAt
    ) {
    }

    public record ResourceRequest(
            @NotNull(message = "资源类型不能为空")
            ResourceType type,
            @NotBlank(message = "资源编号不能为空")
            @Size(max = 128)
            String code,
            @NotBlank(message = "资源名称不能为空")
            @Size(max = 255)
            String name,
            @Size(max = 255)
            String location,
            Integer capacity,
            String openingTime,
            String closingTime,
            @Min(value = 1, message = "数量必须大于 0")
            Integer physicalQuantity,
            @Min(value = 0, message = "维护数量不能小于 0")
            Integer maintenanceCount,
            String imageUrl,
            Boolean active
    ) {
    }

    public record RuleUpdateRequest(
            @Min(0) int cancelDeadlineMinutes,
            @Min(0) int checkInOpenMinutesBefore,
            @Min(0) int checkInCloseMinutesAfter,
            @Min(0) int equipmentReturnGraceMinutes,
            @Min(0) int setupBufferMinutes,
            @Min(0) int cleanupBufferMinutes,
            @Min(0) int minimumNoticeMinutes,
            @Min(1) int maximumAdvanceDays
    ) {
        public RuleUpdateRequest {
            if (maximumAdvanceDays <= 0) {
                maximumAdvanceDays = 90;
            }
        }
    }

    public record RuleView(
            BookingRule rule,
            long impactedBookings
    ) {
    }

    public record UserAdminView(
            String userId,
            String username,
            String displayName,
            String department,
            boolean active,
            List<ActorRole> roles,
            boolean allVenues,
            boolean allEquipment,
            List<String> venueKeys,
            List<String> equipmentKeys,
            int scopeCount
    ) {
    }

    public record UpdatePermissionsRequest(
            @NotEmpty(message = "至少需要一个角色")
            List<@NotNull ActorRole> roles,
            boolean allVenues,
            boolean allEquipment,
            List<String> venueKeys,
            List<String> equipmentKeys
    ) {
    }

    public record AssetAdminView(
            UUID id,
            String equipmentKey,
            String equipmentName,
            String assetCode,
            String serialNumber,
            String state,
            String currentLocation,
            String notes,
            boolean activeLoan
    ) {
    }

    public record UpdateAssetRequest(
            @NotBlank(message = "设备状态不能为空")
            String state,
            @Size(max = 255)
            String currentLocation,
            @Size(max = 1000)
            String notes
    ) {
    }

    public record MaintenanceView(
            UUID id,
            UUID assetId,
            String assetCode,
            String equipmentKey,
            String equipmentName,
            String maintenanceType,
            String status,
            Instant startsAt,
            Instant endsAt,
            String description,
            String handledBy,
            String createdBy,
            Instant createdAt
    ) {
    }

    public record CreateMaintenanceRequest(
            @NotNull(message = "设备实物不能为空")
            UUID assetId,
            @NotBlank(message = "维护类型不能为空")
            String maintenanceType,
            @NotNull(message = "开始时间不能为空")
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            @Size(max = 1000)
            String description
    ) {
    }

    public record UpdateMaintenanceStatusRequest(
            @NotBlank(message = "维护状态不能为空")
            String status
    ) {
    }
}
