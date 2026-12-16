package com.activityreservation.api;

import com.activityreservation.activity.ActivityDtos;
import com.activityreservation.campus.CampusUser;
import com.activityreservation.security.ActorSupport;
import com.activityreservation.waitlist.WaitlistConversionService;
import com.activityreservation.waitlist.WaitlistDtos;
import com.activityreservation.waitlist.WaitlistService;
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
@RequestMapping("/api/waitlists")
public class WaitlistController {

    private final WaitlistService waitlistService;
    private final WaitlistConversionService conversionService;

    public WaitlistController(
            WaitlistService waitlistService,
            WaitlistConversionService conversionService
    ) {
        this.waitlistService = waitlistService;
        this.conversionService = conversionService;
    }

    @GetMapping("/mine")
    public List<WaitlistDtos.WaitlistView> mine(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        return waitlistService.mine(actor.id());
    }

    @PostMapping
    public WaitlistDtos.WaitlistView create(
            Authentication authentication,
            @Valid @RequestBody WaitlistDtos.CreateWaitlistRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return waitlistService.create(actor.id(), request);
    }

    @PostMapping("/{id}/cancel")
    public WaitlistDtos.WaitlistView cancel(
            Authentication authentication,
            @PathVariable UUID id
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return waitlistService.cancel(actor.id(), id);
    }

    @PostMapping("/{id}/create-draft")
    public ActivityDtos.ApplicationView createDraft(
            Authentication authentication,
            @PathVariable UUID id,
            @Valid @RequestBody WaitlistDtos.CreateDraftRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return conversionService.createDraft(actor.id(), id, request);
    }
}
