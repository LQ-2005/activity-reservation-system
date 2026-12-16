package com.activityreservation.api;

import com.activityreservation.agent.AgentDtos;
import com.activityreservation.agent.AgentPlanningService;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.security.ActorSupport;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final AgentPlanningService agentPlanningService;

    public AgentController(AgentPlanningService agentPlanningService) {
        this.agentPlanningService = agentPlanningService;
    }

    @PostMapping("/plan")
    public AgentDtos.PlanResponse plan(
            Authentication authentication,
            @Valid @RequestBody AgentDtos.PlanRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return agentPlanningService.plan(
                actor.id(),
                request.sessionId(),
                request.message()
        );
    }

    @PostMapping("/sessions/{sessionId}/candidates/{snapshotId}/select")
    public AgentDtos.SelectionResponse select(
            Authentication authentication,
            @PathVariable UUID sessionId,
            @PathVariable UUID snapshotId
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return agentPlanningService.select(actor.id(), sessionId, snapshotId);
    }
}
