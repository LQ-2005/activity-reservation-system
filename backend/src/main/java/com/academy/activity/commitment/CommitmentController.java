package com.academy.activity.commitment;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/activities")
public class CommitmentController {

    private final CommitmentService service;

    public CommitmentController(CommitmentService service) {
        this.service = service;
    }

    @PostMapping("/{applicationId}/confirm")
    public CommitmentResponse confirm(
            @PathVariable UUID applicationId,
            @RequestBody(required = false) ConfirmRequest request
    ) {
        return service.confirm(applicationId, request);
    }

    @GetMapping("/{applicationId}/commitment")
    public CommitmentResponse get(@PathVariable UUID applicationId) {
        return service.get(applicationId);
    }
}

