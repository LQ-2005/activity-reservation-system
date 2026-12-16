package com.activityreservation.booking;

import java.util.UUID;

public record BookingRule(
        UUID id,
        String resourceKey,
        int version,
        int cancelDeadlineMinutes,
        int checkInOpenMinutesBefore,
        int checkInCloseMinutesAfter,
        int equipmentReturnGraceMinutes,
        int setupBufferMinutes,
        int cleanupBufferMinutes,
        int minimumNoticeMinutes,
        int maximumAdvanceDays,
        boolean active
) {
}
