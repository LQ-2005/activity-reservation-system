package com.academy.activity.activity;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/activities")
public class ActivityController {

    private final ActivityService service;

    public ActivityController(ActivityService service) {
        this.service = service;
    }

    @PostMapping
    public ActivityResponse create(@Valid @RequestBody CreateActivityRequest request) {
        return service.create(request);
    }

    @GetMapping
    public List<ActivityResponse> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public ActivityResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/{id}/submit")
    public ActivityResponse submit(@PathVariable UUID id) {
        return service.submit(id);
    }

    @PutMapping("/{id}")
    public ActivityResponse update(
            @PathVariable UUID id,
            @Valid @RequestBody CreateActivityRequest request
    ) {
        return service.update(id, request);
    }
}

