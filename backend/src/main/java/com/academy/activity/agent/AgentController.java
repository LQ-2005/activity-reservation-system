package com.academy.activity.agent;

import java.util.Comparator;
import java.util.List;

import com.academy.activity.resource.ResourceItem;
import com.academy.activity.resource.ResourceRepository;
import com.academy.activity.resource.ResourceStatus;
import com.academy.activity.resource.ResourceType;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final ResourceRepository resourceRepository;

    public AgentController(ResourceRepository resourceRepository) {
        this.resourceRepository = resourceRepository;
    }

    @PostMapping("/plan")
    public AgentPlanResponse plan(@Valid @RequestBody AgentPlanRequest request) {
        List<AgentCandidate> candidates = resourceRepository.findAll().stream()
                .filter(item -> item.getResourceType() == ResourceType.VENUE)
                .filter(item -> item.getStatus() == ResourceStatus.AVAILABLE)
                .sorted(Comparator.comparing(ResourceItem::getCapacity))
                .limit(3)
                .map(item -> new AgentCandidate(
                        item.getId(),
                        item.getCapacity(),
                        request.description().contains("投影") || request.description().contains("设备")
                ))
                .toList();
        return new AgentPlanResponse(
                "DRAFT_ONLY",
                "The agent can suggest resources and create a draft, but cannot submit or reserve resources.",
                candidates,
                List.of("Candidates must be validated again before final confirmation.")
        );
    }
}

