package com.activityreservation.catalog;

import com.activityreservation.campus.CampusUser;
import com.activityreservation.common.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ResourceCalendarService {

    private final ResourceCatalogService resourceCatalogService;
    private final JdbcTemplate jdbcTemplate;

    public ResourceCalendarService(
            ResourceCatalogService resourceCatalogService,
            JdbcTemplate jdbcTemplate
    ) {
        this.resourceCatalogService = resourceCatalogService;
        this.jdbcTemplate = jdbcTemplate;
    }

    public ResourceCalendarDtos.ManagedCalendarResponse managedCalendar(
            CampusUser actor,
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
        if (!endsAt.isAfter(startsAt)) {
            throw new BusinessException(
                    "INVALID_TIME_RANGE",
                    "结束时间必须晚于开始时间",
                    HttpStatus.BAD_REQUEST
            );
        }
        List<ResourceCatalogDtos.ResourceView> managedResources = resourceCatalogService
                .resources(null, null)
                .stream()
                .filter(resource -> actor.canManage(resource.key()))
                .toList();
        Set<String> resourceKeys = managedResources.stream()
                .map(ResourceCatalogDtos.ResourceView::key)
                .collect(Collectors.toSet());
        List<ResourceCalendarDtos.CalendarEntry> allEntries = new ArrayList<>();
        allEntries.addAll(confirmedEntries(startsAt, endsAt));
        allEntries.addAll(pendingEntries(startsAt, endsAt));
        allEntries.addAll(jdbcTemplate.query("""
                SELECT id, title, '教务排课' AS owner_name, venue_key AS resource_key,
                       1 AS quantity, starts_at, ends_at
                FROM campus_course WHERE starts_at < ? AND ends_at > ?
                """, (rs,n) -> entry(rs, "COURSE"), endsAt, startsAt));
        Map<String, List<ResourceCalendarDtos.CalendarEntry>> grouped = allEntries.stream()
                .filter(entry -> resourceKeys.contains(entry.resourceKey()))
                .collect(Collectors.groupingBy(
                        ResourceCalendarDtos.CalendarEntry::resourceKey,
                        Collectors.toList()
                ));
        List<ResourceCalendarDtos.ManagedResourceCalendar> resources = managedResources.stream()
                .map(resource -> new ResourceCalendarDtos.ManagedResourceCalendar(
                        resource,
                        grouped.getOrDefault(resource.key(), List.of())
                                .stream()
                                .sorted(java.util.Comparator.comparing(
                                        ResourceCalendarDtos.CalendarEntry::startsAt
                                ))
                                .toList()
                ))
                .toList();
        return new ResourceCalendarDtos.ManagedCalendarResponse(startsAt, endsAt, resources);
    }

    private List<ResourceCalendarDtos.CalendarEntry> confirmedEntries(
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
        return jdbcTemplate.query(
                """
                SELECT a.id, a.title,
                       COALESCE(p.display_name, a.owner_id) AS owner_name,
                       ra.resource_key, ra.quantity, ra.starts_at, ra.ends_at
                FROM resource_allocations ra
                JOIN resource_commitments rc ON rc.id = ra.commitment_id
                JOIN activity_applications a ON a.id = rc.application_id
                LEFT JOIN campus_user_projection p ON p.user_id = a.owner_id
                WHERE rc.status = 'ACTIVE'
                  AND ra.starts_at < ?
                  AND ra.ends_at > ?
                ORDER BY ra.starts_at, a.title
                """,
                (resultSet, rowNumber) -> entry(resultSet, "CONFIRMED"),
                endsAt,
                startsAt
        );
    }

    private List<ResourceCalendarDtos.CalendarEntry> pendingEntries(
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
        return jdbcTemplate.query(
                """
                SELECT DISTINCT a.id, a.title,
                       COALESCE(p.display_name, a.owner_id) AS owner_name,
                       t.resource_key,
                       COALESCE(d.quantity, 1) AS quantity,
                       a.starts_at, a.ends_at
                FROM approval_tasks t
                JOIN activity_applications a ON a.id = t.application_id
                LEFT JOIN resource_demands d
                  ON d.application_id = a.id
                 AND d.resource_key = t.resource_key
                LEFT JOIN campus_user_projection p ON p.user_id = a.owner_id
                WHERE t.status = 'PENDING'
                  AND a.starts_at < ?
                  AND a.ends_at > ?
                ORDER BY a.starts_at, a.title
                """,
                (resultSet, rowNumber) -> entry(resultSet, "PENDING"),
                endsAt,
                startsAt
        );
    }

    private ResourceCalendarDtos.CalendarEntry entry(ResultSet resultSet, String state)
            throws SQLException {
        return new ResourceCalendarDtos.CalendarEntry(
                state,
                resultSet.getObject("id", UUID.class),
                resultSet.getString("title"),
                resultSet.getString("owner_name"),
                resultSet.getString("resource_key"),
                resultSet.getInt("quantity"),
                resultSet.getObject("starts_at", LocalDateTime.class),
                resultSet.getObject("ends_at", LocalDateTime.class)
        );
    }

}
