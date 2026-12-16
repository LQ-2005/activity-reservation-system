package com.activityreservation.analytics;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "app.analytics.projection-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class ResourceUsageProjectionJob {

    private final ResourceUsageProjectionService projectionService;

    public ResourceUsageProjectionJob(ResourceUsageProjectionService projectionService) {
        this.projectionService = projectionService;
    }

    @Scheduled(
            initialDelayString = "${app.analytics.initial-delay-ms:20000}",
            fixedDelayString = "${app.analytics.refresh-interval-ms:600000}"
    )
    public void rebuild() {
        projectionService.rebuildRecentDays(7);
    }
}
