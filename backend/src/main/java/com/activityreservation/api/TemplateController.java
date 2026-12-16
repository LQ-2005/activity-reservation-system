package com.activityreservation.api;

import com.activityreservation.campus.CampusUser;
import com.activityreservation.security.ActorSupport;
import com.activityreservation.template.TemplateDtos;
import com.activityreservation.template.TemplateService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/templates")
public class TemplateController {

    private final TemplateService templateService;

    public TemplateController(TemplateService templateService) {
        this.templateService = templateService;
    }

    @GetMapping("/mine")
    public List<TemplateDtos.TemplateView> mine(Authentication authentication) {
        CampusUser actor = ActorSupport.actor(authentication);
        return templateService.mine(actor.id());
    }

    @PostMapping
    public TemplateDtos.TemplateView create(
            Authentication authentication,
            @Valid @RequestBody TemplateDtos.CreateTemplateRequest request
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return templateService.create(actor.id(), request);
    }

    @PostMapping("/{id}/use")
    public TemplateDtos.TemplateView use(
            Authentication authentication,
            @PathVariable UUID id
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        return templateService.use(actor.id(), id);
    }

    @DeleteMapping("/{id}")
    public void deactivate(
            Authentication authentication,
            @PathVariable UUID id
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        templateService.deactivate(actor.id(), id);
    }
}
