package com.academy.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.academy.activity.commitment.CommitmentRepository;
import com.academy.activity.commitment.CommitmentStatus;
import com.academy.activity.integration.mock.FaultRegistry;
import com.academy.activity.integration.mock.MockCampusGateway;
import com.academy.activity.support.FlowDriver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Reservation integrity: a retried confirmation must not double-book, and two
 * concurrent confirmations for the same venue and window must leave exactly one
 * commitment.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DuplicateAndConcurrentConfirmationTest {

    private static final String VENUE = "V-B205";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private FaultRegistry faults;

    @Autowired
    private MockCampusGateway gateway;

    @Autowired
    private CommitmentRepository commitments;

    private FlowDriver flow;

    @BeforeEach
    void setUp() {
        flow = new FlowDriver(mockMvc, objectMapper);
        faults.reset();
        gateway.syncAll();
    }

    @AfterEach
    void tearDown() {
        faults.reset();
        gateway.syncAll();
    }

    @Test
    @DisplayName("同一申请重复确认返回同一条承诺，不重复占用")
    void repeatedConfirmationReturnsSameCommitment() throws Exception {
        Instant start = Instant.now().plus(46, ChronoUnit.DAYS);
        UUID activityId = UUID.fromString(
                flow.approvedActivity("Idempotent confirmation", VENUE, 60, start,
                        start.plus(2, ChronoUnit.HOURS)));
        String requestId = UUID.randomUUID().toString();

        String first = mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String second = mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(second).get("id").asText())
                .isEqualTo(objectMapper.readTree(first).get("id").asText());
        assertThat(commitments.findAll().stream()
                .filter(item -> item.getApplicationId().equals(activityId)))
                .as("one application may own only one commitment")
                .hasSize(1);
    }

    @Test
    @DisplayName("两笔并发确认同一场地同一时段，只有一笔成功")
    void concurrentConfirmationsProduceSingleCommitment() throws Exception {
        Instant start = Instant.now().plus(47, ChronoUnit.DAYS);
        Instant end = start.plus(2, ChronoUnit.HOURS);

        UUID first = UUID.fromString(flow.approvedActivity("Concurrent A", VENUE, 60, start, end));
        UUID second = UUID.fromString(flow.approvedActivity("Concurrent B", VENUE, 60, start, end));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (UUID activityId : List.of(first, second)) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                        .andReturn().getResponse().getStatus();
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get(15, TimeUnit.SECONDS));
        }
        pool.shutdownNow();

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(commitments.findAll().stream()
                .filter(item -> VENUE.equals(item.getResourceId()))
                .filter(item -> item.getStatus() == CommitmentStatus.CONFIRMED)
                .filter(item -> item.getStartAt().isBefore(end) && item.getEndAt().isAfter(start))
                .count())
                .as("only one commitment may cover the requested window")
                .isEqualTo(1);
    }

    @Test
    @Disabled("等待 feature/backend-core 合并：main 尚未实现 IDEMPOTENCY_KEY_REUSED")
    @DisplayName("同一幂等键用于另一个申请时被拒绝")
    void idempotencyKeyCannotBeReusedAcrossApplications() throws Exception {
        Instant start = Instant.now().plus(48, ChronoUnit.DAYS);
        UUID first = UUID.fromString(
                flow.approvedActivity("Key owner", VENUE, 60, start, start.plus(1, ChronoUnit.HOURS)));
        UUID second = UUID.fromString(
                flow.approvedActivity("Key intruder", VENUE, 60,
                        start.plus(3, ChronoUnit.HOURS), start.plus(4, ChronoUnit.HOURS)));
        String requestId = UUID.randomUUID().toString();

        mockMvc.perform(post("/api/activities/{id}/confirm", first)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/activities/{id}/confirm", second)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isConflict());
    }
}
