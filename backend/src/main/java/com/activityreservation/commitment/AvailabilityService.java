package com.activityreservation.commitment;

import com.activityreservation.activity.ActivityApplicationEntity;
import com.activityreservation.activity.ResourceDemandEntity;
import com.activityreservation.booking.BookingRule;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.campus.CampusGateway;
import com.activityreservation.domain.CommitmentStatus;
import com.activityreservation.domain.ResourceType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

@Service
public class AvailabilityService {

    private final ResourceAllocationRepository allocationRepository;
    private final CampusGateway campusGateway;
    private final com.activityreservation.campus.CampusSchedule campus;
    private final JdbcTemplate jdbcTemplate;
    private final BookingRuleService bookingRuleService;

    public AvailabilityService(
            ResourceAllocationRepository allocationRepository,
            CampusGateway campusGateway,
            com.activityreservation.campus.CampusSchedule campus,
            JdbcTemplate jdbcTemplate,
            BookingRuleService bookingRuleService
    ) {
        this.allocationRepository = allocationRepository;
        this.campusGateway = campusGateway;
        this.campus = campus;
        this.jdbcTemplate = jdbcTemplate;
        this.bookingRuleService = bookingRuleService;
    }

    public int reservedQuantity(String resourceKey, LocalDateTime startsAt, LocalDateTime endsAt) {
        return reservedQuantity(resourceKey, startsAt, endsAt, null);
    }

    public int reservedQuantity(
            String resourceKey,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            UUID excludedApplicationId
    ) {
        List<ResourceAllocationEntity> overlaps = excludedApplicationId == null
                ? allocationRepository.findOverlaps(
                        resourceKey,
                        startsAt,
                        endsAt,
                        CommitmentStatus.ACTIVE
                )
                : allocationRepository.findOverlapsExcluding(
                        resourceKey,
                        startsAt,
                        endsAt,
                        CommitmentStatus.ACTIVE,
                        excludedApplicationId
                );
        return overlaps
                .stream()
                .mapToInt(ResourceAllocationEntity::getQuantity)
                .sum();
    }

    public Map<String, Integer> reservedQuantities(
            Collection<String> resourceKeys,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            UUID excludedApplicationId
    ) {
        if (resourceKeys.isEmpty()) {
            return Map.of();
        }
        List<Object[]> rows = excludedApplicationId == null
                ? allocationRepository.sumOverlaps(
                        resourceKeys,
                        startsAt,
                        endsAt,
                        CommitmentStatus.ACTIVE
                )
                : allocationRepository.sumOverlapsExcluding(
                        resourceKeys,
                        startsAt,
                        endsAt,
                        CommitmentStatus.ACTIVE,
                        excludedApplicationId
                );
        Map<String, Integer> result = new HashMap<>();
        for (Object[] row : rows) {
            result.put((String) row[0], ((Number) row[1]).intValue());
        }
        return result;
    }

    public int availableQuantity(String equipmentCode, LocalDateTime startsAt, LocalDateTime endsAt) {
        return availableQuantity(equipmentCode, startsAt, endsAt, null);
    }

    public int availableQuantity(
            String equipmentCode,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            UUID excludedApplicationId
    ) {
        Integer assetCount = jdbcTemplate.queryForObject(
                """
                SELECT CASE WHEN count(*)=0 THEN NULL ELSE
                  count(*) FILTER (WHERE state IN ('AVAILABLE', 'RESERVED', 'LOANED')) END
                FROM equipment_asset WHERE equipment_key = ?
                """,
                Integer.class,
                ResourceType.EQUIPMENT.name() + ":" + equipmentCode
        );
        int physical = assetCount == null
                ? campusGateway.requireEquipment(equipmentCode).availableInventory()
                : assetCount;
        return Math.max(0, physical - reservedQuantity(
                ResourceType.EQUIPMENT.name() + ":" + equipmentCode,
                startsAt,
                endsAt,
                excludedApplicationId
        ));
    }

    public Map<String, Integer> lendableAssetCounts(Collection<String> equipmentKeys) {
        if (equipmentKeys.isEmpty()) {
            return Map.of();
        }
        List<String> keys = new ArrayList<>(equipmentKeys);
        String placeholders = String.join(", ", keys.stream().map(key -> "?").toList());
        List<Object> arguments = new ArrayList<>(keys);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT equipment_key,
                       count(*) FILTER (
                           WHERE state IN ('AVAILABLE', 'RESERVED', 'LOANED')
                       ) AS asset_count
                FROM equipment_asset
                WHERE equipment_key IN (%s)
                GROUP BY equipment_key
                """.formatted(placeholders),
                arguments.toArray()
        );
        Map<String, Integer> result = new HashMap<>();
        for (Map<String, Object> row : rows) {
            result.put(
                    (String) row.get("equipment_key"),
                    ((Number) row.get("asset_count")).intValue()
            );
        }
        return result;
    }

    public boolean venueAvailable(String venueCode, LocalDateTime startsAt, LocalDateTime endsAt) {
        return venueAvailable(venueCode, startsAt, endsAt, null);
    }

    public boolean venueAvailable(
            String venueCode,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            UUID excludedApplicationId
    ) {
        return !courses(startsAt, endsAt).containsKey("VENUE:" + venueCode) && reservedQuantity(
                ResourceType.VENUE.name() + ":" + venueCode,
                startsAt,
                endsAt,
                excludedApplicationId
        ) == 0;
    }

    public Map<String,String> courses(LocalDateTime start, LocalDateTime end) {
        return campus.courses(start,end);
    }

    public String verifySources(ActivityApplicationEntity application, List<String> conflicts) {
        return verifySourcesForDemands(application.getDemands(), conflicts);
    }

    public String verifySourcesForDemands(Collection<ResourceDemandEntity> demands, List<String> conflicts) {
        return campus.verify(demands.stream()
                .anyMatch(d -> d.getResourceType() == ResourceType.EQUIPMENT), conflicts);
    }

    public List<String> conflicts(ActivityApplicationEntity application) {
        return conflicts(application, null);
    }

    public List<String> conflicts(
            ActivityApplicationEntity application,
            UUID excludedApplicationId
    ) {
        return conflicts(
                application,
                excludedApplicationId,
                bookingRuleService::currentForResource
        );
    }

    public List<String> conflicts(
            ActivityApplicationEntity application,
            UUID excludedApplicationId,
            Function<String, BookingRule> ruleResolver
    ) {
        List<String> conflicts = new ArrayList<>();
        for (ResourceDemandEntity demand : application.getDemands()) {
            BookingRule rule = ruleResolver.apply(demand.getResourceKey());
            LocalDateTime effectiveStartsAt = effectiveStartsAt(
                    demand.getStartsAt(),
                    rule
            );
            LocalDateTime effectiveEndsAt = effectiveEndsAt(
                    demand.getEndsAt(),
                    rule
            );
            if (!Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM resource_catalog WHERE resource_key=? AND active)",
                    Boolean.class, demand.getResourceKey()))) {
                conflicts.add(demand.getResourceKey() + " 已停用");
                continue;
            }
            if (demand.getResourceType() == ResourceType.VENUE) {
                var venue = campusGateway.requireVenue(demand.getResourceCode());
                if (venue.capacity() < application.getParticipantCount()) conflicts.add("场地容量不足");
                if (!effectiveStartsAt.toLocalDate().equals(effectiveEndsAt.toLocalDate())
                        || effectiveStartsAt.toLocalTime().isBefore(java.time.LocalTime.parse(venue.openingTime()))
                        || effectiveEndsAt.toLocalTime().isAfter(java.time.LocalTime.parse(venue.closingTime()))) {
                    conflicts.add("场地在活动及布撤场时段不开放");
                }
                String course = courses(effectiveStartsAt, effectiveEndsAt).get(demand.getResourceKey());
                if (course != null) conflicts.add("教务排课冲突：" + venue.name() + " · " + course);
                else if (!venueAvailable(
                        demand.getResourceCode(),
                        effectiveStartsAt,
                        effectiveEndsAt,
                        excludedApplicationId
                )) {
                    conflicts.add("场地 " + demand.getResourceCode() + " 在该时段已被占用");
                }
            } else {
                int available = availableQuantity(
                        demand.getResourceCode(),
                        effectiveStartsAt,
                        effectiveEndsAt,
                        excludedApplicationId
                );
                if (available < demand.getQuantity()) {
                    conflicts.add("设备 " + demand.getResourceCode() + " 库存不足，仅剩 " + available + " 件");
                }
            }
        }
        return conflicts;
    }

    public LocalDateTime effectiveStartsAt(LocalDateTime startsAt) {
        return effectiveStartsAt(startsAt, bookingRuleService.current());
    }

    public LocalDateTime effectiveEndsAt(LocalDateTime endsAt) {
        return effectiveEndsAt(endsAt, bookingRuleService.current());
    }

    private LocalDateTime effectiveStartsAt(LocalDateTime startsAt, BookingRule rule) {
        return startsAt.minusMinutes(rule.setupBufferMinutes());
    }

    private LocalDateTime effectiveEndsAt(LocalDateTime endsAt, BookingRule rule) {
        return endsAt.plusMinutes(rule.cleanupBufferMinutes());
    }
}
