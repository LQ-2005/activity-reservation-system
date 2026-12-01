package com.academy.activity.approval;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/approvals")
public class ApprovalController {

    private final ApprovalService service;

    public ApprovalController(ApprovalService service) {
        this.service = service;
    }

    @GetMapping
    public List<ApprovalResponse> list(
            @RequestParam String assigneeRole,
            @RequestParam(required = false) ApprovalStatus status
    ) {
        return service.list(assigneeRole, status);
    }

    @PostMapping("/{taskId}/decision")
    public ApprovalDecisionResponse decide(
            @PathVariable UUID taskId,
            @Valid @RequestBody ApprovalDecisionRequest request
    ) {
        return service.decide(taskId, request);
    }
}

