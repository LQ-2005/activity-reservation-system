package com.activityreservation.config;

import com.activityreservation.operations.NoShowReleaseService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "app.booking.no-show-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class NoShowReleaseJob {

    private final NoShowReleaseService releaseService;

    public NoShowReleaseJob(NoShowReleaseService releaseService) {
        this.releaseService = releaseService;
    }

    @Scheduled(
            initialDelayString = "${app.booking.no-show-initial-delay-ms:10000}",
            fixedDelayString = "${app.booking.no-show-sweep-ms:60000}"
    )
    public void releaseExpiredBookings() {
        releaseService.releaseEligibleActivities();
    }
}
