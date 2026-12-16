package com.activityreservation.catalog;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class ResourceCalendarDtos {

    private ResourceCalendarDtos() {
    }

    public record CalendarEntry(
            String state,
            UUID applicationId,
            String applicationTitle,
            String ownerName,
            String resourceKey,
            int quantity,
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
    }

    public record ManagedResourceCalendar(
            ResourceCatalogDtos.ResourceView resource,
            List<CalendarEntry> entries
    ) {
    }

    public record ManagedCalendarResponse(
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            List<ManagedResourceCalendar> resources
    ) {
    }
}
