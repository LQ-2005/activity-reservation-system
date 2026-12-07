package com.academy.activity.integration.web;

import java.util.UUID;

import com.academy.activity.activity.ActivityRepository;
import com.academy.activity.integration.guard.ExternalDataGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Applies {@link ExternalDataGuard} to {@code POST /api/activities/{id}/confirm}.
 *
 * <p>Deliberately implemented as an interceptor instead of editing the
 * commitment service: the integration package stays additive, so the
 * reservation core keeps a single owner and no merge conflict.</p>
 */
@Component
public class ConfirmExternalDataInterceptor implements HandlerInterceptor {

    private static final String PREFIX = "/api/activities/";
    private static final String SUFFIX = "/confirm";

    private final ActivityRepository activityRepository;
    private final ExternalDataGuard guard;

    public ConfirmExternalDataInterceptor(ActivityRepository activityRepository, ExternalDataGuard guard) {
        this.activityRepository = activityRepository;
        this.guard = guard;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        UUID activityId = extractActivityId(request.getRequestURI());
        if (activityId == null) {
            return true;
        }
        activityRepository.findById(activityId)
                .ifPresent(application -> guard.assertConfirmable(application.getVenueId()));
        return true;
    }

    private UUID extractActivityId(String uri) {
        int start = uri.indexOf(PREFIX);
        if (start < 0) {
            return null;
        }
        String remainder = uri.substring(start + PREFIX.length());
        int slash = remainder.indexOf('/');
        if (slash <= 0 || !remainder.substring(slash).equals(SUFFIX)) {
            return null;
        }
        try {
            return UUID.fromString(remainder.substring(0, slash));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
