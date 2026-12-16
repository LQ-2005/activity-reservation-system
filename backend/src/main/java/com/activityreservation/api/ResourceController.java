package com.activityreservation.api;

import com.activityreservation.activity.ActivityApplicationRepository;
import com.activityreservation.catalog.ResourceCatalogDtos;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.catalog.ResourceCalendarDtos;
import com.activityreservation.catalog.ResourceCalendarService;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.common.BusinessException;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.security.ActorSupport;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/resources")
public class ResourceController {

    private final ResourceCatalogService catalogService;
    private final ResourceCalendarService calendarService;
    private final ActivityApplicationRepository applicationRepository;

    public ResourceController(
            ResourceCatalogService catalogService,
            ResourceCalendarService calendarService,
            ActivityApplicationRepository applicationRepository
    ) {
        this.catalogService = catalogService;
        this.calendarService = calendarService;
        this.applicationRepository = applicationRepository;
    }

    @GetMapping
    public List<ResourceCatalogDtos.ResourceView> resources(
            Authentication authentication,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime startsAt,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime endsAt,
            @RequestParam(required = false) UUID excludeApplicationId
    ) {
        if (excludeApplicationId != null) {
            CampusUser actor = ActorSupport.actor(authentication);
            var application = applicationRepository.findById(excludeApplicationId)
                    .orElseThrow(() -> new BusinessException(
                            "APPLICATION_NOT_FOUND",
                            "活动申请不存在",
                            HttpStatus.NOT_FOUND
                    ));
            if (!application.getOwnerId().equals(actor.id())
                    && !actor.hasRole(ActorRole.SYSTEM_ADMIN)) {
                throw new BusinessException(
                        "CHANGE_RESOURCE_QUERY_DENIED",
                        "不能排除其他活动的资源占用",
                        HttpStatus.FORBIDDEN
                );
            }
        }
        return catalogService.resources(startsAt, endsAt, excludeApplicationId);
    }

    @GetMapping("/managed-calendar")
    public ResourceCalendarDtos.ManagedCalendarResponse managedCalendar(
            Authentication authentication,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime startsAt,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime endsAt
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return calendarService.managedCalendar(actor, startsAt, endsAt);
    }
}
