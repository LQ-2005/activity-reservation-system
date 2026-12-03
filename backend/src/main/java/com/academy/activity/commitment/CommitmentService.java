package com.academy.activity.commitment;

import java.util.UUID;

import com.academy.activity.activity.ActivityApplication;
import com.academy.activity.activity.ActivityRepository;
import com.academy.activity.activity.ActivityStatus;
import com.academy.activity.common.BusinessException;
import com.academy.activity.resource.ResourceService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CommitmentService {

    private final CommitmentRepository commitmentRepository;
    private final ActivityRepository activityRepository;
    private final ResourceService resourceService;

    public CommitmentService(
            CommitmentRepository commitmentRepository,
            ActivityRepository activityRepository,
            ResourceService resourceService
    ) {
        this.commitmentRepository = commitmentRepository;
        this.activityRepository = activityRepository;
        this.resourceService = resourceService;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public CommitmentResponse confirm(UUID applicationId, ConfirmRequest request) {
        ActivityApplication application = activityRepository.findByIdForUpdate(applicationId)
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.NOT_FOUND, "ACTIVITY_NOT_FOUND", "Activity not found"));

        ReservationCommitment existing = commitmentRepository
                .findByApplicationIdAndStatus(applicationId, CommitmentStatus.CONFIRMED)
                .orElse(null);
        if (existing != null) {
            return CommitmentResponse.from(existing);
        }

        if (application.getStatus() != ActivityStatus.APPROVAL_PASSED) {
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "APPROVAL_NOT_COMPLETE",
                    "All approvals must be completed before confirmation"
            );
        }

        String requestId = request == null || request.requestId() == null || request.requestId().isBlank()
                ? UUID.randomUUID().toString()
                : request.requestId().trim();
        ReservationCommitment sameRequest = commitmentRepository.findByRequestId(requestId).orElse(null);
        if (sameRequest != null) {
            if (sameRequest.getApplicationId().equals(applicationId)) {
                return CommitmentResponse.from(sameRequest);
            }
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "IDEMPOTENCY_KEY_REUSED",
                    "The idempotency key is already used by another application"
            );
        }

        resourceService.lockVenue(application.getVenueId());
        existing = commitmentRepository
                .findByApplicationIdAndStatus(applicationId, CommitmentStatus.CONFIRMED)
                .orElse(null);
        if (existing != null) {
            return CommitmentResponse.from(existing);
        }

        long overlaps = commitmentRepository.countOverlaps(
                application.getVenueId(),
                CommitmentStatus.CONFIRMED,
                application.getStartAt(),
                application.getEndAt()
        );
        if (overlaps > 0) {
            application.setStatus(ActivityStatus.CONFLICT);
            activityRepository.save(application);
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "RESERVATION_CONFLICT",
                    "The venue is already committed for the requested time"
            );
        }

        ReservationCommitment commitment = new ReservationCommitment(
                application.getId(),
                application.getVenueId(),
                application.getStartAt(),
                application.getEndAt(),
                requestId
        );
        commitmentRepository.save(commitment);
        application.setStatus(ActivityStatus.CONFIRMED);
        activityRepository.save(application);
        return CommitmentResponse.from(commitment);
    }

    @Transactional(readOnly = true)
    public CommitmentResponse get(UUID applicationId) {
        return commitmentRepository
                .findByApplicationIdAndStatus(applicationId, CommitmentStatus.CONFIRMED)
                .map(CommitmentResponse::from)
                .orElseThrow(() -> new BusinessException(
                        HttpStatus.NOT_FOUND,
                        "COMMITMENT_NOT_FOUND",
                        "No active commitment for the activity"
                ));
    }
}

