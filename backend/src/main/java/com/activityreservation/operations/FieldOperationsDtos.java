package com.activityreservation.operations;

import com.activityreservation.domain.ApplicationStatus;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class FieldOperationsDtos {

    private FieldOperationsDtos() {
    }

    public enum ReturnCondition {
        GOOD,
        DAMAGED,
        MISSING,
        INCOMPLETE
    }

    public record CheckInRequest(
            Integer attendeeCount,
            @Size(max = 1000, message = "签到备注不能超过 1000 个字符")
            String notes
    ) {
    }

    public record CheckoutRequest(
            @NotEmpty(message = "请选择需要借出的设备")
            List<@NotNull(message = "设备编号不能为空") UUID> assetIds,
            LocalDateTime dueAt,
            @Size(max = 1000, message = "借出备注不能超过 1000 个字符")
            String notes
    ) {
    }

    public record ReturnRequest(
            @NotNull(message = "请选择设备归还状态")
            ReturnCondition condition,
            @Size(max = 1000, message = "异常说明不能超过 1000 个字符")
            String issueDescription
    ) {
    }

    public record FieldApplicationView(
            UUID id,
            String ownerId,
            String ownerName,
            String title,
            String purpose,
            int participantCount,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            ApplicationStatus status,
            long version
    ) {
    }

    public record CheckInView(
            Instant checkedInAt,
            String checkedInByName,
            Integer attendeeCount,
            boolean doorAccessGranted,
            String notes
    ) {
    }

    public record AssetView(
            UUID id,
            String equipmentKey,
            String equipmentName,
            String assetCode,
            String serialNumber,
            String state,
            String currentLocation,
            String notes
    ) {
    }

    public record EquipmentGroupView(
            String resourceKey,
            String equipmentCode,
            String equipmentName,
            int requestedQuantity,
            int loanedQuantity,
            int returnedQuantity,
            List<AssetView> assets
    ) {
    }

    public record LoanView(
            UUID id,
            UUID assetId,
            String assetCode,
            String equipmentKey,
            String equipmentName,
            String borrowerName,
            String checkedOutByName,
            Instant checkedOutAt,
            Instant dueAt,
            String status,
            String notes,
            Instant returnedAt,
            String returnCondition,
            Boolean accepted,
            String issueDescription
    ) {
    }

    public record AffectedReservationView(
            UUID applicationId,
            String title,
            String ownerName,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            int quantity
    ) {
    }

    public record FieldActivityView(
            FieldApplicationView application,
            CheckInView checkIn,
            List<EquipmentGroupView> equipment,
            List<LoanView> loans,
            List<AffectedReservationView> affectedReservations,
            boolean canCheckIn,
            boolean canCheckOut,
            boolean canComplete,
            String completionHint, LocalDateTime dueAt, String onsiteName
    ) {
    }

    public record ReturnResult(
            FieldActivityView activity,
            List<AffectedReservationView> affectedReservations
    ) {
    }
}
