package com.activityreservation.config;

import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.commitment.ResourceLockEntity;
import com.activityreservation.commitment.ResourceLockRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(20)
public class ResourceLockInitializer implements ApplicationRunner {

    private final ResourceCatalogService catalogService;
    private final ResourceLockRepository lockRepository;

    public ResourceLockInitializer(
            ResourceCatalogService catalogService,
            ResourceLockRepository lockRepository
    ) {
        this.catalogService = catalogService;
        this.lockRepository = lockRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        catalogService.resourceKeys().stream()
                .filter(key -> !lockRepository.existsById(key))
                .map(ResourceLockEntity::new)
                .forEach(lockRepository::save);
    }
}
