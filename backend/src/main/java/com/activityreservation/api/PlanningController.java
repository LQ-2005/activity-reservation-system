package com.activityreservation.api;

import com.activityreservation.campus.CampusUser;
import com.activityreservation.planning.PlanningDtos;
import com.activityreservation.planning.PlanningService;
import com.activityreservation.security.ActorSupport;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@RestController
@RequestMapping("/api/planning")
public class PlanningController {

    private final PlanningService planningService;

    public PlanningController(PlanningService planningService) {
        this.planningService = planningService;
    }

    @GetMapping("/candidates")
    public PlanningDtos.CandidateResponse candidates(
            Authentication authentication,
            @RequestParam LocalDate date,
            @RequestParam LocalTime startsAt,
            @RequestParam LocalTime endsAt,
            @RequestParam int participants,
            @RequestParam(defaultValue = "") List<String> equipment,
            @RequestParam(required = false) String venueCode
    ) {
        CampusUser actor = ActorSupport.actor(authentication);
        List<PlanningDtos.EquipmentRequirement> requirements = equipment.stream()
                .filter(value -> value.contains(":"))
                .map(value -> {
                    String[] parts = value.split(":", 2);
                    return new PlanningDtos.EquipmentRequirement(parts[0], Integer.parseInt(parts[1]));
                })
                .toList();
        PlanningDtos.CandidateRequest request = new PlanningDtos.CandidateRequest(
                date,
                startsAt,
                endsAt,
                participants,
                requirements,
                venueCode
        );
        return planningService.candidates(actor.id(), request);
    }
}
