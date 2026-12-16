package com.activityreservation.operations;

import com.activityreservation.activity.ActivityApplicationEntity;
import com.activityreservation.activity.ActivityApplicationRepository;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.commitment.ResourceCommitmentRepository;
import com.activityreservation.commitment.ResourceAllocationEntity;
import com.activityreservation.domain.ApplicationStatus;
import com.activityreservation.domain.CommitmentStatus;
import com.activityreservation.notification.NotificationOutboxService;
import com.activityreservation.waitlist.WaitlistService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.List;
import java.util.ArrayList;

@Service
public class NoShowReleaseService {

    private static final String SYSTEM_ACTOR = "system:no-show";
    private static final String CANCELLATION_REASON = "签到截止后未到场，自动释放预约资源";

    private final ActivityApplicationRepository applicationRepository;
    private final ResourceCommitmentRepository commitmentRepository;
    private final JdbcTemplate jdbcTemplate;
    private final NotificationOutboxService notificationOutboxService;
    private final BookingRuleService bookingRuleService;
    private final WaitlistService waitlistService;

    public NoShowReleaseService(
            ActivityApplicationRepository applicationRepository,
            ResourceCommitmentRepository commitmentRepository,
            JdbcTemplate jdbcTemplate,
            NotificationOutboxService notificationOutboxService,
            BookingRuleService bookingRuleService,
            WaitlistService waitlistService
    ) {
        this.applicationRepository = applicationRepository;
        this.commitmentRepository = commitmentRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.notificationOutboxService = notificationOutboxService;
        this.bookingRuleService = bookingRuleService;
        this.waitlistService = waitlistService;
    }

    @Transactional
    public int releaseEligibleActivities() {
        LocalDateTime now = LocalDateTime.now();
        int released = 0;
        for (UUID applicationId : applicationRepository.findNoShowCandidateIds(now)) {
            ActivityApplicationEntity application = applicationRepository
                    .findByIdForUpdate(applicationId)
                    .orElse(null);
            LocalDateTime cutoff = now.minusMinutes(
                    bookingRuleService.ruleForApplication(applicationId)
                            .checkInCloseMinutesAfter()
            );
            if (application == null
                    || application.getStatus() != ApplicationStatus.CONFIRMED
                    || !application.getStartsAt().isBefore(cutoff)
                    || hasCheckedIn(applicationId)) {
                continue;
            }
            List<ResourceAllocationEntity> releasedAllocations = new ArrayList<>();
            commitmentRepository
                    .findByApplicationIdAndStatus(applicationId, CommitmentStatus.ACTIVE)
                    .ifPresent(commitment -> {
                        releasedAllocations.addAll(commitment.getAllocations());
                        commitment.release();
                        commitmentRepository.save(commitment);
                    });
            jdbcTemplate.update(
                    """
                    UPDATE approval_tasks
                    SET status = 'CANCELLED',
                        decided_by = ?,
                        reason = ?,
                        decided_at = CURRENT_TIMESTAMP
                    WHERE application_id = ?
                      AND status = 'PENDING'
                    """,
                    SYSTEM_ACTOR,
                    CANCELLATION_REASON,
                    applicationId
            );
            jdbcTemplate.update(
                    """
                    UPDATE activity_change_request
                    SET status = 'FAILED',
                        reason = ?,
                        decided_at = CURRENT_TIMESTAMP
                    WHERE application_id = ?
                      AND status IN ('PENDING', 'NEEDS_CHANGE')
                    """,
                    CANCELLATION_REASON,
                    applicationId
            );
            application.setStatus(ApplicationStatus.CANCELLED);
            recordStatusHistory(applicationId);
            recordAudit(applicationId);
            notificationOutboxService.publish(
                    applicationId,
                    "ACTIVITY_CANCELLED_NO_SHOW",
                    application.getOwnerId(),
                    "未到场活动已自动取消",
                    "“" + application.getTitle()
                            + "”在签到截止后仍未签到，预约已自动取消，所占资源已经释放。"
            );
            waitlistService.matchReleasedAllocations(releasedAllocations);
            released++;
        }
        return released;
    }

    private boolean hasCheckedIn(UUID applicationId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM check_in_record WHERE application_id = ?",
                Integer.class,
                applicationId
        );
        return count != null && count > 0;
    }

    private void recordStatusHistory(UUID applicationId) {
        jdbcTemplate.update(
                """
                INSERT INTO activity_status_history (
                    id, application_id, from_status, to_status,
                    actor_id, reason, occurred_at
                ) VALUES (?, ?, 'CONFIRMED', 'CANCELLED', ?, ?, CURRENT_TIMESTAMP)
                """,
                UUID.randomUUID(),
                applicationId,
                SYSTEM_ACTOR,
                CANCELLATION_REASON
        );
    }

    private void recordAudit(UUID applicationId) {
        jdbcTemplate.update(
                """
                INSERT INTO operation_audit (
                    actor_id, action, aggregate_type, aggregate_id,
                    before_state, after_state, metadata
                ) VALUES (
                    ?, 'AUTO_CANCEL_NO_SHOW', 'ACTIVITY_APPLICATION', ?,
                    CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb)
                )
                """,
                SYSTEM_ACTOR,
                applicationId,
                "{\"status\":\"CONFIRMED\"}",
                "{\"status\":\"CANCELLED\"}",
                "{\"trigger\":\"CHECK_IN_DEADLINE_PASSED\"}"
        );
    }

}
