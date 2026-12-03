package com.academy.activity.activity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.academy.activity.approval.ApprovalService;
import com.academy.activity.common.BusinessException;
import com.academy.activity.resource.ResourceItem;
import com.academy.activity.resource.ResourceService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ActivityService {

    private final ActivityRepository repository;
    private final ResourceService resourceService;
    private final ApprovalService approvalService;

    public ActivityService(
            ActivityRepository repository,
            ResourceService resourceService,
            ApprovalService approvalService
    ) {
        this.repository = repository;
        this.resourceService = resourceService;
        this.approvalService = approvalService;
    }

    @Transactional
    public ActivityResponse create(CreateActivityRequest request) {
        validateRequest(request);
        ActivityApplication application = new ActivityApplication(
                request.title().trim(),
                request.activityType(),
                request.organizerRef().trim(),
                request.participantCount(),
                request.openScope(),
                request.riskLevel(),
                request.venueId(),
                request.requiresEquipment(),
                request.startAt(),
                request.endAt()
        );
        return ActivityResponse.from(repository.save(application));
    }

    @Transactional(readOnly = true)
    public List<ActivityResponse> list() {
        return repository.findAllByOrderByCreatedAtDesc().stream()
                .map(ActivityResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ActivityResponse get(UUID id) {
        return ActivityResponse.from(require(id));
    }

    @Transactional
    public ActivityResponse submit(UUID id) {
        ActivityApplication application = requireForUpdate(id);
        if (application.getStatus() != ActivityStatus.DRAFT
                && application.getStatus() != ActivityStatus.NEEDS_INFO) {
            throw new BusinessException(
                    HttpStatus.CONFLICT, "INVALID_ACTIVITY_STATUS", "Only draft or returned activities can be submitted");
        }
        application.setStatus(ActivityStatus.PENDING_APPROVAL);
        repository.save(application);
        approvalService.createTasksFor(application);
        return ActivityResponse.from(application);
    }

    @Transactional
    public ActivityResponse update(UUID id, CreateActivityRequest request) {
        ActivityApplication application = requireForUpdate(id);
        if (application.getStatus() != ActivityStatus.DRAFT
                && application.getStatus() != ActivityStatus.NEEDS_INFO) {
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "INVALID_ACTIVITY_STATUS",
                    "Only draft or returned activities can be edited"
            );
        }
        validateRequest(request);
        application.updateDetails(
                request.title().trim(),
                request.activityType(),
                request.organizerRef().trim(),
                request.participantCount(),
                request.openScope(),
                request.riskLevel(),
                request.venueId(),
                request.requiresEquipment(),
                request.startAt(),
                request.endAt()
        );
        return ActivityResponse.from(repository.save(application));
    }

    @Transactional(readOnly = true)
    public ActivityApplication require(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Activity not found: " + id));
    }

    @Transactional
    public ActivityApplication requireForUpdate(UUID id) {
        return repository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Activity not found: " + id));
    }

    private void validateRequest(CreateActivityRequest request) {
        if (!request.endAt().isAfter(request.startAt())) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", "End time must be after start time");
        }
        ResourceItem venue = resourceService.requireVenue(request.venueId());
        if (venue.getCapacity() != null && request.participantCount() > venue.getCapacity()) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "VENUE_CAPACITY_EXCEEDED",
                    "Participant count exceeds venue capacity"
            );
        }
    }
}

