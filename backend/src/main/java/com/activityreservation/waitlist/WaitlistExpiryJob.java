package com.activityreservation.waitlist;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "app.waitlist.expiry-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class WaitlistExpiryJob {

    private final WaitlistService waitlistService;

    public WaitlistExpiryJob(WaitlistService waitlistService) {
        this.waitlistService = waitlistService;
    }

    @Scheduled(
            initialDelayString = "${app.waitlist.initial-delay-ms:10000}",
            fixedDelayString = "${app.waitlist.sweep-ms:60000}"
    )
    public void expire() {
        waitlistService.expireOverdueWaitlists();
    }
}
