package com.activityreservation.notification;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "app.notification.dispatch-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class NotificationDispatchJob {

    private final NotificationDispatchService dispatchService;

    public NotificationDispatchJob(NotificationDispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @Scheduled(
            initialDelayString = "${app.notification.initial-delay-ms:5000}",
            fixedDelayString = "${app.notification.dispatch-interval-ms:10000}"
    )
    public void dispatch() {
        dispatchService.dispatchPending();
    }
}
