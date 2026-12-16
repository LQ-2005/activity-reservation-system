package com.activityreservation.catalog;

import com.activityreservation.campus.CampusEquipment;
import com.activityreservation.campus.CampusGateway;
import com.activityreservation.campus.CampusVenue;
import com.activityreservation.commitment.AvailabilityService;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ResourceType;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class ResourceCatalogService {

    private final CampusGateway campusGateway;
    private final AvailabilityService availabilityService;
    private final ResourceImageResolver imageResolver;
    private final JdbcTemplate jdbcTemplate;

    public ResourceCatalogService(
            CampusGateway campusGateway,
            AvailabilityService availabilityService,
            ResourceImageResolver imageResolver,
            JdbcTemplate jdbcTemplate
    ) {
        this.campusGateway = campusGateway;
        this.availabilityService = availabilityService;
        this.imageResolver = imageResolver;
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<ResourceCatalogDtos.ResourceView> resources(
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
        return resources(startsAt, endsAt, null);
    }

    public List<ResourceCatalogDtos.ResourceView> resources(
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            UUID excludedApplicationId
    ) {
        if (startsAt != null && endsAt != null && !endsAt.isAfter(startsAt)) {
            throw new BusinessException(
                    "INVALID_TIME_RANGE",
                    "结束时间必须晚于开始时间",
                    HttpStatus.BAD_REQUEST
            );
        }
        LocalDateTime effectiveStart = startsAt == null ? LocalDateTime.now().plusHours(1) : startsAt;
        LocalDateTime effectiveEnd = endsAt == null ? effectiveStart.plusHours(2) : endsAt;
        Set<String> inactiveKeys = new HashSet<>(jdbcTemplate.queryForList(
                "SELECT resource_key FROM resource_catalog WHERE active = FALSE",
                String.class
        ));
        List<CampusVenue> venues = campusGateway.venues().stream()
                .filter(venue -> !inactiveKeys.contains(
                        ResourceType.VENUE.name() + ":" + venue.code()
                ))
                .toList();
        List<CampusEquipment> equipmentItems = campusGateway.equipment().stream()
                .filter(item -> !inactiveKeys.contains(
                        ResourceType.EQUIPMENT.name() + ":" + item.code()
                ))
                .toList();
        List<String> resourceKeys = new ArrayList<>();
        venues.forEach(venue -> resourceKeys.add(ResourceType.VENUE.name() + ":" + venue.code()));
        equipmentItems.forEach(item ->
                resourceKeys.add(ResourceType.EQUIPMENT.name() + ":" + item.code())
        );
        List<String> equipmentKeys = equipmentItems.stream()
                .map(item -> ResourceType.EQUIPMENT.name() + ":" + item.code())
                .toList();
        java.util.Map<String, Integer> reserved = availabilityService.reservedQuantities(
                resourceKeys,
                effectiveStart,
                effectiveEnd,
                excludedApplicationId
        );
        java.util.Map<String, Integer> assetCounts =
                availabilityService.lendableAssetCounts(equipmentKeys);
        List<ResourceCatalogDtos.ResourceView> result = new ArrayList<>();
        var courses = availabilityService.courses(effectiveStart, effectiveEnd);
        for (CampusVenue venue : venues) {
            boolean insideOpeningHours = withinOpeningHours(
                    venue,
                    effectiveStart,
                    effectiveEnd
            );
            boolean unoccupied = reserved.getOrDefault(
                    ResourceType.VENUE.name() + ":" + venue.code(),
                    0
            ) == 0;
            String course = courses.get("VENUE:" + venue.code());
            boolean available = insideOpeningHours && unoccupied && course == null;
            String availabilityMessage = !insideOpeningHours
                    ? "非开放时段"
                    : course != null ? "教务排课 · " + course : !unoccupied ? "已被占用" : "可用";
            result.add(new ResourceCatalogDtos.ResourceView(
                    ResourceType.VENUE.name() + ":" + venue.code(),
                    ResourceType.VENUE,
                    venue.code(),
                    venue.name(),
                    venue.building(),
                    venue.capacity(),
                    venue.openingTime(),
                    venue.closingTime(),
                    available ? 1 : 0,
                    available ? 1 : 0,
                    venue.doorEnabled(),
                    availabilityMessage,
                    imageResolver.forVenue(venue.code())
            ));
        }
        for (CampusEquipment equipment : equipmentItems) {
            String resourceKey = ResourceType.EQUIPMENT.name() + ":" + equipment.code();
            int physical = assetCounts.getOrDefault(resourceKey, equipment.availableInventory());
            int available = Math.max(
                    0,
                    physical - reserved.getOrDefault(resourceKey, 0)
            );
            String availabilityMessage = available > 0
                    ? "可用 " + available + " 件"
                    : "库存不足";
            result.add(new ResourceCatalogDtos.ResourceView(
                    ResourceType.EQUIPMENT.name() + ":" + equipment.code(),
                    ResourceType.EQUIPMENT,
                    equipment.code(),
                    equipment.name(),
                    "现代教育技术中心",
                    null,
                    null,
                    null,
                    equipment.availableInventory(),
                    available,
                    false,
                    availabilityMessage,
                    imageResolver.forEquipment(equipment.code())
            ));
        }
        return result;
    }

    public List<String> resourceKeys() {
        List<String> keys = new ArrayList<>();
        campusGateway.venues().forEach(item -> keys.add("VENUE:" + item.code()));
        campusGateway.equipment().forEach(item -> keys.add("EQUIPMENT:" + item.code()));
        return keys;
    }

    public boolean isActive(String resourceKey) {
        Integer count = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM resource_catalog
                WHERE resource_key = ?
                  AND active = TRUE
                """,
                Integer.class,
                resourceKey
        );
        return count != null && count > 0;
    }

    public Set<String> activeResourceKeys() {
        return Set.copyOf(jdbcTemplate.queryForList(
                """
                SELECT resource_key
                FROM resource_catalog
                WHERE active = TRUE
                """,
                String.class
        ));
    }

    private boolean withinOpeningHours(
            CampusVenue venue,
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
        if (!startsAt.toLocalDate().equals(endsAt.toLocalDate())) {
            return false;
        }
        LocalTime openingTime = LocalTime.parse(venue.openingTime());
        LocalTime closingTime = LocalTime.parse(venue.closingTime());
        return !startsAt.toLocalTime().isBefore(openingTime)
                && !endsAt.toLocalTime().isAfter(closingTime);
    }
}
