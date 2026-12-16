package com.activityreservation.config;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityApplicationRepository;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.domain.ResourceType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
@Order(30)
@ConditionalOnProperty(name = "app.demo.seed-enabled", havingValue = "true", matchIfMissing = true)
public class DemoDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);

    private final ActivityApplicationRepository applicationRepository;
    private final ActivityWorkflowService workflowService;

    public DemoDataInitializer(
            ActivityApplicationRepository applicationRepository,
            ActivityWorkflowService workflowService
    ) {
        this.applicationRepository = applicationRepository;
        this.workflowService = workflowService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (applicationRepository.count() == 0) {
            seedDemoApplication();
        }
    }

    private void seedDemoApplication() {
        try {
            LocalDateTime startsAt = LocalDateTime.now().plusDays(7).withMinute(0).withSecond(0).withNano(0);
            ActivityDtos.ApplicationView application = workflowService.create(
                    "u-student-001",
                    new ActivityDtos.CreateRequest(
                            "秋季社团招新说明会",
                            "面向新生的社团介绍与现场答疑，需要投影和无线话筒。",
                            60,
                            startsAt,
                            startsAt.plusHours(2),
                            List.of(
                                    new ActivityDtos.DemandRequest(ResourceType.VENUE, "A201", 1),
                                    new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "projector", 1),
                                    new ActivityDtos.DemandRequest(ResourceType.EQUIPMENT, "wireless-microphone", 2)
                            )
                    )
            );
            workflowService.submit("u-student-001", application.id());
        } catch (RuntimeException exception) {
            log.warn("Demo application was not created: {}", exception.getMessage());
        }
    }
}
