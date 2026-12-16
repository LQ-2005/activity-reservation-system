package com.activityreservation.api;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.security.ActorSupport;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/approval-tasks")
public class ApprovalController {

    private final ActivityWorkflowService workflowService;

    public ApprovalController(ActivityWorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @GetMapping("/inbox")
    public List<ActivityDtos.TaskView> inbox(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        return workflowService.inbox(actor.id());
    }

    @PostMapping("/{id}/decision")
    public ActivityDtos.ApplicationView decide(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody ActivityDtos.DecisionRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return workflowService.decide(actor.id(), id, request);
    }
}
