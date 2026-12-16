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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/field")
public class FieldController {

    private final ActivityWorkflowService workflowService;
    private final FieldOperationsService fieldOperationsService;

    public FieldController(
            ActivityWorkflowService workflowService,
            FieldOperationsService fieldOperationsService
    ) {
        this.workflowService = workflowService;
        this.fieldOperationsService = fieldOperationsService;
    }

    @GetMapping("/activities")
    public List<ActivityDtos.ApplicationView> activities(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        return workflowService.fieldActivities(actor.id());
    }

    @GetMapping("/activities/{id}")
    public FieldOperationsDtos.FieldActivityView detail(
            Authentication authentication,
            @PathVariable UUID id
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return fieldOperationsService.detail(actor.id(), id);
    }

    @PostMapping("/activities/{id}/check-in")
    public FieldOperationsDtos.FieldActivityView checkIn(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody FieldOperationsDtos.CheckInRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return fieldOperationsService.checkIn(actor.id(), id, request);
    }

    @PostMapping("/activities/{id}/loans")
    public FieldOperationsDtos.FieldActivityView checkout(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody FieldOperationsDtos.CheckoutRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return fieldOperationsService.checkout(actor.id(), id, request);
    }

    @PostMapping("/loans/{id}/return")
    public FieldOperationsDtos.ReturnResult returnLoan(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody FieldOperationsDtos.ReturnRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return fieldOperationsService.returnLoan(actor.id(), id, request);
    }

    @PostMapping("/activities/{id}/complete")
    public FieldOperationsDtos.FieldActivityView complete(
            Authentication authentication,
            @PathVariable UUID id
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return fieldOperationsService.complete(actor.id(), id);
    }
}
