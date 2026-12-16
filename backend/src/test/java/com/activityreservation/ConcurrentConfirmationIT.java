package com.activityreservation;

import com.activityreservation.activity.ActivityDtos.*;
import com.activityreservation.activity.ActivityWorkflowService;
import com.activityreservation.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Requires a disposable DB. Both threads have to commit, so a rollback-only test would be misleading. */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named="TEST_DATABASE_URL", matches=".*/campuscheck")
class ConcurrentConfirmationIT {
    @Autowired ActivityWorkflowService workflow;
    @Autowired JdbcTemplate db;

    @Test
    void onlyOneApplicantGetsTheVenueAndEquipmentInTwentyRaces() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 20; i++) {
                var left = pending("u-student-001", i);
                var right = pending("u-equipment-admin-001", i);
                var gate = new CyclicBarrier(2);
                var one = pool.submit(() -> confirm(left,gate));
                var two = pool.submit(() -> confirm(right,gate));
                var outcomes = List.of(one.get(20,TimeUnit.SECONDS), two.get(20,TimeUnit.SECONDS));
                assertThat(outcomes).extracting(ApplicationView::status)
                        .containsExactlyInAnyOrder(ApplicationStatus.CONFIRMED, ApplicationStatus.CONFLICT_PENDING);
                var winner = outcomes.stream().filter(v -> v.status()==ApplicationStatus.CONFIRMED).findFirst().orElseThrow();
                var loser = outcomes.stream().filter(v -> v.status()==ApplicationStatus.CONFLICT_PENDING).findFirst().orElseThrow();
                assertThat(count(winner.id())).isEqualTo(2);
                assertThat(count(loser.id())).isZero();
                for (var result : outcomes) workflow.cancel(result.ownerId(),result.id());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private int count(UUID id) {
        return db.queryForObject("""
                SELECT count(*) FROM resource_allocations a JOIN resource_commitments c ON a.commitment_id=c.id
                WHERE c.application_id=? AND c.status='ACTIVE'
                """, Integer.class, id);
    }

    private UUID pending(String actor, int day) {
        var start = LocalDate.now().plusDays(41+day).atTime(10,0);
        var draft = workflow.create(actor,new CreateRequest("并发校验", "场地和设备整单确认",20,start,start.plusHours(1),
                List.of(new DemandRequest(ResourceType.VENUE,"A102",1),new DemandRequest(ResourceType.EQUIPMENT,"speaker",1))));
        var tasks = workflow.submit(actor,draft.id()).approvalTasks();
        var equipment = tasks.stream().filter(t -> t.resourceType()==ResourceType.EQUIPMENT).findFirst().orElseThrow();
        workflow.decide("u-admin-001",equipment.id(),new DecisionRequest(DecisionType.APPROVE,"通过"));
        return tasks.stream().filter(t -> t.resourceType()==ResourceType.VENUE).findFirst().orElseThrow().id();
    }

    private ApplicationView confirm(UUID task, CyclicBarrier gate) throws Exception {
        gate.await(10,TimeUnit.SECONDS);
        return workflow.decide("u-venue-approver-001",task,new DecisionRequest(DecisionType.APPROVE,"通过"));
    }
}
