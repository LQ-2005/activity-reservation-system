package com.activityreservation.api;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.changemgmt.ChangeDtos;
import com.activityreservation.changemgmt.ChangeWorkflowService;
import com.activityreservation.security.ActorSupport;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class ChangeController {

    private final ChangeWorkflowService changeService;

    public ChangeController(ChangeWorkflowService changeService) {
        this.changeService = changeService;
    }

    @PostMapping("/applications/{id}/changes")
    public ChangeDtos.ChangeRequestView create(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody ChangeDtos.CreateChangeRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return changeService.create(actor.id(), id, request);
    }

    @GetMapping("/change-requests/mine")
    public List<ChangeDtos.ChangeRequestView> mine(
            Authentication authentication,
            @RequestParam(required = false) UUID applicationId
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return changeService.mine(actor.id(), applicationId);
    }

    @GetMapping("/change-requests/inbox")
    public List<ChangeDtos.ChangeApprovalView> inbox(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        return changeService.inbox(actor.id());
    }

    @PostMapping("/change-requests/items/{id}/decision")
    public ChangeDtos.ChangeRequestView decide(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody ActivityDtos.DecisionRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return changeService.decide(
                actor.id(),
                id,
                request.decision(),
                request.reason()
        );
    }
}
