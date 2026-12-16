package com.activityreservation.admin;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "app.maintenance.auto-process-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class MaintenanceLifecycleJob {

    private final AdminService adminService;

    public MaintenanceLifecycleJob(AdminService adminService) {
        this.adminService = adminService;
    }

    @Scheduled(
            initialDelayString = "${app.maintenance.initial-delay-ms:15000}",
            fixedDelayString = "${app.maintenance.sweep-ms:60000}"
    )
    public void processDueMaintenance() {
        adminService.processDueMaintenance();
    }
}
