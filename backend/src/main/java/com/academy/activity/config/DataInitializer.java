package com.academy.activity.config;

import java.time.Instant;

import com.academy.activity.resource.ResourceItem;
import com.academy.activity.resource.ResourceRepository;
import com.academy.activity.resource.ResourceStatus;
import com.academy.activity.resource.ResourceType;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DataInitializer {

    @Bean
    CommandLineRunner seedResources(ResourceRepository repository) {
        return args -> {
            if (repository.count() > 0) {
                return;
            }
            repository.save(new ResourceItem(
                    "V-A201",
                    "A201 多功能厅",
                    ResourceType.VENUE,
                    80,
                    ResourceStatus.AVAILABLE,
                    "MOCK_VENUE",
                    "seed-v1",
                    Instant.now()
            ));
            repository.save(new ResourceItem(
                    "V-B205",
                    "B205 报告厅",
                    ResourceType.VENUE,
                    160,
                    ResourceStatus.AVAILABLE,
                    "MOCK_VENUE",
                    "seed-v1",
                    Instant.now()
            ));
            repository.save(new ResourceItem(
                    "E-PROJ-01",
                    "投影仪 P1-021",
                    ResourceType.EQUIPMENT,
                    null,
                    ResourceStatus.AVAILABLE,
                    "MOCK_ASSET",
                    "seed-v1",
                    Instant.now()
            ));
        };
    }
}

