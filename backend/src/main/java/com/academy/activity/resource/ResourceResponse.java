package com.academy.activity.resource;

import java.time.Instant;

public record ResourceResponse(
        String id,
        String name,
        ResourceType resourceType,
        Integer capacity,
        ResourceStatus status,
        String sourceSystem,
        String sourceVersion,
        Instant capturedAt
) {
    public static ResourceResponse from(ResourceItem item) {
        return new ResourceResponse(
                item.getId(),
                item.getName(),
                item.getResourceType(),
                item.getCapacity(),
                item.getStatus(),
                item.getSourceSystem(),
                item.getSourceVersion(),
                item.getCapturedAt()
        );
    }
}

