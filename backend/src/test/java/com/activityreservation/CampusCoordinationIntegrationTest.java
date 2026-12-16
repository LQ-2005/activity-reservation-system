package com.activityreservation;

import com.activityreservation.activity.ActivityDtos.*;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.campus.CampusSchedule;
import com.activityreservation.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CampusCoordinationIntegrationTest {
    static final String STUDENT = "u-student-001", ADMIN = "u-admin-001";
    final LocalDateTime start = LocalDate.now().plusDays(36).atTime(10,0);
    @Autowired ActivityWorkflowService workflow;
    @Autowired CampusSchedule campus;
    @Autowired JdbcTemplate db;

    CreateRequest request(LocalDateTime time, Scenario scenario) {
        return new CreateRequest("技术沙龙", "交流学习", 30, time, time.plusHours(1),
                List.of(new DemandRequest(ResourceType.VENUE,"A201",1)), scenario);
    }

    ApplicationView submit(Scenario scenario) {
        var draft = workflow.create(STUDENT, request(start,scenario));
        return workflow.submit(STUDENT, draft.id());
    }

    ApplicationView approve(ApplicationView pending) {
        var result = pending;
        for (var task : pending.approvalTasks()) {
            if (task.status() == ApprovalStatus.PENDING)
                result = workflow.decide(ADMIN, task.id(), new DecisionRequest(DecisionType.APPROVE,"通过"));
        }
        return result;
    }

    @Test
    void courseAddedDuringReviewPreventsFalseNotificationAndAllowsResubmission() {
        var pending = submit(null);
        campus.add(ADMIN,new CampusSchedule.Slot("VENUE:A201","数据结构",start,start.plusHours(1)));
        var blocked = approve(pending);
        assertThat(blocked.status()).isEqualTo(ApplicationStatus.CONFLICT_PENDING);
        assertThat(blocked.conflictReason()).contains("教务排课","数据结构");
        assertThat(blocked.commitmentId()).isNull();
        assertThat(db.queryForList("SELECT event_type FROM notification_outbox WHERE aggregate_id=?",
                String.class,blocked.id())).contains("APPLICATION_CONFLICT_PENDING").doesNotContain("APPLICATION_CONFIRMED");
        var check = campus.overview().pending().stream().filter(c -> c.id().equals(blocked.id())).findFirst().orElseThrow();
        campus.review(ADMIN,check.id(),new CampusSchedule.Review(check.version(),"请改到下午"));
        assertThat(campus.overview().pending()).noneMatch(c -> c.id().equals(blocked.id()));
        assertThat(db.queryForObject("SELECT status FROM activity_applications WHERE id=?",String.class,check.id()))
                .isEqualTo("CONFLICT_PENDING");
        var revised = workflow.updateDraft(STUDENT,blocked.id(),request(start.plusHours(3),null));
        assertThat(revised.conflictReason()).isNull();
        assertThat(approve(workflow.submit(STUDENT,revised.id())).status()).isEqualTo(ApplicationStatus.CONFIRMED);
    }

    @ParameterizedTest
    @ValueSource(strings={"STALE","INVALID","OFFLINE"})
    void unavailableDataPreservesDraftAndBlocksFinalCommit(String state) {
        campus.sync(ADMIN,"VENUE",state);
        var blocked = approve(submit(null));
        assertThat(blocked.status()).isEqualTo(ApplicationStatus.CONFLICT_PENDING);
        assertThat(blocked.sourceEvidence()).contains(state);
        assertThat(blocked.commitmentId()).isNull();
        campus.sync(ADMIN,"VENUE","READY");
        assertThat(approve(submit(null)).commitmentId()).isNotNull();
    }

    @Test
    void audienceAndRiskGenerateOnlyRequiredApprovals() {
        var recruitment = submit(new Scenario(ActivityType.RECRUITMENT,OpenScope.INTERNAL,RiskLevel.LOW,"新生",null));
        assertThat(recruitment.approvalTasks()).extracting(TaskView::requiredRole)
                .containsExactlyInAnyOrder("VENUE_APPROVER","ACTIVITY_REVIEWER");
        var lecture = submit(new Scenario(ActivityType.LECTURE,OpenScope.INTERNAL,RiskLevel.MEDIUM,"实验班",null));
        assertThat(lecture.approvalTasks()).extracting(TaskView::requiredRole)
                .containsExactlyInAnyOrder("VENUE_APPROVER","SAFETY_REVIEWER");
    }

    @Test
    void venueDisabledAfterSubmissionBlocksConfirmation() {
        var pending = submit(null);
        db.update("UPDATE resource_catalog SET active=false WHERE resource_key='VENUE:A201'");
        var blocked = approve(pending);
        assertThat(blocked.conflictReason()).contains("停用");
        assertThat(blocked.commitmentId()).isNull();
    }

    @Test
    void publicPerformanceRequiresBothCampusReviews() {
        var pending = submit(new Scenario(ActivityType.PERFORMANCE,OpenScope.PUBLIC,RiskLevel.HIGH,
                "校内外观众","u-venue-approver-001"));
        assertThat(pending.approvalTasks()).extracting(TaskView::requiredRole)
                .containsExactlyInAnyOrder("ACTIVITY_REVIEWER","SAFETY_REVIEWER","VENUE_APPROVER");
        assertThat(pending.approvalTasks()).allMatch(t -> !t.basis().isBlank());
        assertThat(approve(pending).commitmentId()).isNotNull();
        assertThat(workflow.fieldActivities("u-venue-approver-001")).extracting(ApplicationView::id).contains(pending.id());
        assertThat(workflow.fieldActivities(STUDENT)).extracting(ApplicationView::id).doesNotContain(pending.id());
    }

    @Test
    void courseDoesNotOverwriteConfirmedBooking() {
        var confirmed = approve(submit(null));
        assertThat(confirmed.sourceEvidence()).contains("场地与教务排课");
        assertThatThrownBy(() -> campus.add(ADMIN, new CampusSchedule.Slot("VENUE:A201","冲突课程",start,start.plusHours(1))))
                .hasMessageContaining("正式预约");
    }
}
