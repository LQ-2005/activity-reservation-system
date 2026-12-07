package com.academy.activity.integration.web;

import com.academy.activity.common.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Read-only enforcement for the reservation agent.
 *
 * <p>When the caller identifies itself as {@code AGENT} through the
 * {@code X-Actor-Role} header, every state-changing endpoint is rejected with
 * {@code 403 AGENT_WRITE_FORBIDDEN}. The agent's own planning endpoint stays
 * available because it only produces candidates.</p>
 *
 * <p>This is an authorization stand-in: real campus identity is out of scope,
 * but the boundary the agent must never cross is demonstrable and testable.</p>
 */
@Component
public class AgentReadOnlyInterceptor implements HandlerInterceptor {

    public static final String ACTOR_HEADER = "X-Actor-Role";
    public static final String AGENT = "AGENT";
    public static final String PLANNING_PATH = "/api/agent/plan";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String actor = request.getHeader(ACTOR_HEADER);
        if (actor == null || !AGENT.equalsIgnoreCase(actor.trim())) {
            return true;
        }

        String method = request.getMethod();
        if (HttpMethod.GET.matches(method)
                || HttpMethod.HEAD.matches(method)
                || HttpMethod.OPTIONS.matches(method)) {
            return true;
        }

        String path = request.getRequestURI();
        if (PLANNING_PATH.equals(path)) {
            return true;
        }

        throw new BusinessException(
                HttpStatus.FORBIDDEN,
                "AGENT_WRITE_FORBIDDEN",
                "The reservation agent is read-only and cannot call " + method + " " + path
        );
    }
}
