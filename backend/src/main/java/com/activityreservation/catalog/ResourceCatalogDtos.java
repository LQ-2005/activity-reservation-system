package com.activityreservation.catalog;

import com.activityreservation.domain.ResourceType;

public final class ResourceCatalogDtos {

    private ResourceCatalogDtos() {
    }

    public record ResourceView(
            String key,
            ResourceType type,
            String code,
            String name,
            String location,
            Integer capacity,
            String openingTime,
            String closingTime,
            int physicalQuantity,
            int availableQuantity,
            boolean doorEnabled,
            String availabilityMessage,
            String imageUrl
    ) {
    }
}
