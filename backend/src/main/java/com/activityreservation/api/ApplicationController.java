package com.activityreservation.api;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.operations.FieldOperationsDtos;
import com.activityreservation.operations.FieldOperationsService;
import com.activityreservation.security.ActorSupport;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/applications")
public class ApplicationController {

    private final ActivityWorkflowService workflowService;
    private final FieldOperationsService fieldOperationsService;

    public ApplicationController(
            ActivityWorkflowService workflowService,
            FieldOperationsService fieldOperationsService
    ) {
        this.workflowService = workflowService;
        this.fieldOperationsService = fieldOperationsService;
    }

    @GetMapping("/contacts")
    public List<ActivityDtos.Contact> contacts(Authentication authentication) {
        return workflowService.contacts(ActorSupport.actor(authentication).id());
    }

    @GetMapping("/mine")
    public List<ActivityDtos.ApplicationView> mine(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        return workflowService.mine(actor.id());
    }

    @PostMapping
    public ActivityDtos.ApplicationView create(
            Authentication authentication,
            @Valid @RequestBody ActivityDtos.CreateRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return workflowService.create(actor.id(), request);
    }

    @PutMapping("/{id}")
    public ActivityDtos.ApplicationView updateDraft(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody ActivityDtos.CreateRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return workflowService.updateDraft(actor.id(), id, request);
    }

    @PostMapping("/{id}/submit")
    public ActivityDtos.ApplicationView submit(
            Authentication authentication,
            @PathVariable UUID id
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return workflowService.submit(actor.id(), id);
    }

    @PostMapping("/{id}/cancel")
    public ActivityDtos.ApplicationView cancel(
            Authentication authentication,
            @PathVariable UUID id
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return workflowService.cancel(actor.id(), id);
    }

    @PostMapping("/{id}/check-in")
    public ActivityDtos.ApplicationView checkIn(
            Authentication authentication,
            @PathVariable UUID id,
            @RequestBody(required = false) FieldOperationsDtos.CheckInRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        FieldOperationsDtos.FieldActivityView detail =
                fieldOperationsService.checkIn(actor.id(), id, request);
        return workflowService.mine(actor.id()).stream()
                .filter(item -> item.id().equals(detail.application().id()))
                .findFirst()
                .orElseThrow();
    }
}
