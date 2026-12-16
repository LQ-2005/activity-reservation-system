package com.activityreservation.planning;

import com.activityreservation.campus.CampusEquipment;
import com.activityreservation.campus.CampusGateway;
import com.activityreservation.campus.CampusVenue;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.commitment.AvailabilityService;
import com.activityreservation.common.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class PlanningService {

    private final CampusGateway campusGateway;
    private final AvailabilityService availabilityService;
    private final ResourceCatalogService resourceCatalogService;
    private final BookingRuleService bookingRuleService;

    public PlanningService(
            CampusGateway campusGateway,
            AvailabilityService availabilityService,
            ResourceCatalogService resourceCatalogService,
            BookingRuleService bookingRuleService
    ) {
        this.campusGateway = campusGateway;
        this.availabilityService = availabilityService;
        this.resourceCatalogService = resourceCatalogService;
        this.bookingRuleService = bookingRuleService;
    }

    public PlanningDtos.CandidateResponse candidates(
            String actorId,
            PlanningDtos.CandidateRequest request
    ) {
        validate(request);
        LocalDateTime startsAt = LocalDateTime.of(request.date(), request.startsAt());
        LocalDateTime endsAt = LocalDateTime.of(request.date(), request.endsAt());
        var rule = bookingRuleService.current();
        LocalDateTime now = LocalDateTime.now();
        if (startsAt.isBefore(now.plusMinutes(rule.minimumNoticeMinutes()))
                || startsAt.isAfter(now.plusDays(rule.maximumAdvanceDays()))) {
            throw new BusinessException(
                    "INVALID_PLANNING_WINDOW",
                    "所选日期超出当前允许的预约时间范围",
                    HttpStatus.BAD_REQUEST
            );
        }
        CampusVenue preferredVenue = request.preferredVenueCode() == null
                || request.preferredVenueCode().isBlank()
                ? null
                : campusGateway.venues().stream()
                        .filter(item -> item.code().equals(request.preferredVenueCode()))
                        .findFirst()
                        .orElse(null);

        List<PlanningDtos.Candidate> candidates = new ArrayList<>();
        for (CampusVenue venue : campusGateway.venues()) {
            if (!resourceCatalogService.isActive("VENUE:" + venue.code())) {
                continue;
            }
            if (venue.capacity() < request.participants()) {
                continue;
            }
            var venueRule = bookingRuleService.currentForResource("VENUE:" + venue.code());
            var start = startsAt.minusMinutes(venueRule.setupBufferMinutes());
            var end = endsAt.plusMinutes(venueRule.cleanupBufferMinutes());
            if (!start.toLocalDate().equals(end.toLocalDate())
                    || start.toLocalTime().isBefore(java.time.LocalTime.parse(venue.openingTime()))
                    || end.toLocalTime().isAfter(java.time.LocalTime.parse(venue.closingTime()))
                    || startsAt.isBefore(now.plusMinutes(venueRule.minimumNoticeMinutes()))
                    || startsAt.isAfter(now.plusDays(venueRule.maximumAdvanceDays()))
                    || !availabilityService.venueAvailable(venue.code(), start, end)) {
                continue;
            }
            List<PlanningDtos.EquipmentAvailability> equipmentAvailability = new ArrayList<>();
            boolean equipmentFeasible = true;
            for (PlanningDtos.EquipmentRequirement requirement : request.equipment()) {
                CampusEquipment equipment = campusGateway.requireEquipment(requirement.code());
                var equipmentRule = bookingRuleService.currentForResource("EQUIPMENT:" + equipment.code());
                int available = !startsAt.isBefore(now.plusMinutes(equipmentRule.minimumNoticeMinutes()))
                        && !startsAt.isAfter(now.plusDays(equipmentRule.maximumAdvanceDays()))
                        && resourceCatalogService.isActive(
                        "EQUIPMENT:" + equipment.code()
                )
                        ? availabilityService.availableQuantity(
                                equipment.code(),
                                startsAt.minusMinutes(equipmentRule.setupBufferMinutes()),
                                endsAt.plusMinutes(equipmentRule.cleanupBufferMinutes())
                        )
                        : 0;
                equipmentFeasible &= available >= requirement.quantity();
                equipmentAvailability.add(new PlanningDtos.EquipmentAvailability(
                        equipment.code(),
                        equipment.name(),
                        requirement.quantity(),
                        available
                ));
            }
            boolean doorAccess = campusGateway.canOpenDoor(actorId, venue.code());
            String explanation;
            if (!equipmentFeasible) {
                explanation = "场地可用，但部分设备库存不足";
            } else if (preferredVenue != null
                    && !preferredVenue.code().equals(venue.code())) {
                explanation = "原场地“" + preferredVenue.name()
                        + "”当前不可用，推荐替代场地";
            } else if (preferredVenue != null) {
                explanation = "原场地当前可用，容量、设备和进入权限符合条件";
            } else {
                explanation = "场地容量、当前占用、设备库存和进入权限均符合条件";
            }
            candidates.add(new PlanningDtos.Candidate(
                    "VENUE:" + venue.code(),
                    venue.code(),
                    venue.name(),
                    venue.capacity(),
                    doorAccess,
                    equipmentFeasible,
                    equipmentAvailability,
                    explanation
            ));
        }
        candidates.sort(Comparator
                .comparing(PlanningDtos.Candidate::equipmentFeasible).reversed()
                .thenComparing(PlanningDtos.Candidate::doorAccess, Comparator.reverseOrder())
                .thenComparingInt(PlanningDtos.Candidate::capacity));
        return new PlanningDtos.CandidateResponse(
                preferredVenue == null
                        ? "DETERMINISTIC_MOCK"
                        : "ALTERNATIVE_RECOMMENDATION",
                "方案根据当前资源情况生成，提交前将再次确认可用性。",
                candidates.stream().limit(3).toList()
        );
    }

    private void validate(PlanningDtos.CandidateRequest request) {
        if (request.date() == null || request.startsAt() == null || request.endsAt() == null) {
            throw new BusinessException("INVALID_PLANNING_TIME", "请提供日期、开始时间和结束时间", HttpStatus.BAD_REQUEST);
        }
        if (!request.endsAt().isAfter(request.startsAt())) {
            throw new BusinessException("INVALID_PLANNING_TIME", "结束时间必须晚于开始时间", HttpStatus.BAD_REQUEST);
        }
        if (request.participants() < 1) {
            throw new BusinessException("INVALID_PARTICIPANTS", "参与人数必须大于 0", HttpStatus.BAD_REQUEST);
        }
    }
}
