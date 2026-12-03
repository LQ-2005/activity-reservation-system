package com.academy.activity;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class BackendWorkflowTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CommitmentRepository commitmentRepository;

    @Test
    void rejectsParticipantCountAboveVenueCapacity() throws Exception {
        String body = createBody(
                "Oversized activity",
                "V-A201",
                81,
                futureWindow(4)
        );

        mockMvc.perform(post("/api/activities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VENUE_CAPACITY_EXCEEDED")));
    }

    @Test
    void returnedActivityCanBeEditedAndResubmitted() throws Exception {
        Instant start = Instant.now().plus(5, ChronoUnit.DAYS);
        JsonNode activity = createActivity(
                "Returned activity",
                "V-A201",
                20,
                new Window(start, start.plus(2, ChronoUnit.HOURS))
        );
        String activityId = activity.get("id").asText();

        mockMvc.perform(post("/api/activities/{id}/submit", activityId))
                .andExpect(status().isOk());

        String taskId = findPendingApproval("VENUE_MANAGER", activityId).get("id").asText();

        mockMvc.perform(post("/api/approvals/{id}/decision", taskId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"NEEDS_INFO\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("DECISION_COMMENT_REQUIRED")));

        mockMvc.perform(post("/api/approvals/{id}/decision", taskId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"NEEDS_INFO\",\"comment\":\"Add security plan\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applicationStatus", is("NEEDS_INFO")));

        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("APPROVAL_NOT_COMPLETE")));

        String updateBody = createBody(
                "Returned activity updated",
                "V-A201",
                20,
                new Window(start, start.plus(2, ChronoUnit.HOURS))
        );
        mockMvc.perform(put("/api/activities/{id}", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title", is("Returned activity updated")))
                .andExpect(jsonPath("$.status", is("NEEDS_INFO")));

        mockMvc.perform(post("/api/activities/{id}/submit", activityId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")));

        JsonNode replacementTask = findPendingApproval("VENUE_MANAGER", activityId);
        if (replacementTask.get("id").asText().equals(taskId)) {
            throw new AssertionError("Resubmission should replace the previous approval task");
        }
        approve(replacementTask.get("id").asText());

        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("CONFIRMED")));
    }

    @Test
    void rejectedActivityCannotBeConfirmed() throws Exception {
        Instant start = Instant.now().plus(6, ChronoUnit.DAYS);
        JsonNode activity = createActivity(
                "Rejected activity",
                "V-B205",
                40,
                new Window(start, start.plus(2, ChronoUnit.HOURS))
        );
        String activityId = activity.get("id").asText();

        mockMvc.perform(post("/api/activities/{id}/submit", activityId))
                .andExpect(status().isOk());
        String taskId = findPendingApproval("VENUE_MANAGER", activityId).get("id").asText();
        mockMvc.perform(post("/api/approvals/{id}/decision", taskId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"REJECTED\",\"comment\":\"Insufficient justification\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applicationStatus", is("REJECTED")));

        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("APPROVAL_NOT_COMPLETE")));
    }

    @Test
    void secondOverlappingApplicationEntersConflictState() throws Exception {
        Instant start = Instant.now().plus(10, ChronoUnit.DAYS);
        Window window = new Window(start, start.plus(2, ChronoUnit.HOURS));
        String firstId = createActivity("First B205 activity", "V-B205", 30, window).get("id").asText();
        String secondId = createActivity("Second B205 activity", "V-B205", 30, window).get("id").asText();

        approveOnlyTask(firstId);
        approveOnlyTask(secondId);

        mockMvc.perform(post("/api/activities/{id}/confirm", firstId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/activities/{id}/confirm", secondId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("RESERVATION_CONFLICT")));

        mockMvc.perform(get("/api/activities/{id}", secondId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("CONFLICT")));

        assertEquals(
                1L,
                commitmentRepository.countOverlaps(
                        "V-B205",
                        CommitmentStatus.CONFIRMED,
                        window.start(),
                        window.end()
                )
        );
    }

    @Test
    void concurrentOverlappingConfirmationsCreateOnlyOneCommitment() throws Exception {
        Instant start = Instant.now().plus(20, ChronoUnit.DAYS);
        Window window = new Window(start, start.plus(2, ChronoUnit.HOURS));
        String firstId = createActivity("Concurrent activity one", "V-A201", 25, window).get("id").asText();
        String secondId = createActivity("Concurrent activity two", "V-A201", 25, window).get("id").asText();
        approveOnlyTask(firstId);
        approveOnlyTask(secondId);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch startSignal = new CountDownLatch(1);
        try {
            Future<Integer> first = executor.submit(() -> confirmWhenReleased(
                    firstId, ready, startSignal));
            Future<Integer> second = executor.submit(() -> confirmWhenReleased(
                    secondId, ready, startSignal));
            if (!ready.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Confirmation workers did not become ready");
            }
            startSignal.countDown();

            List<Integer> statuses = new ArrayList<>(List.of(
                    first.get(15, TimeUnit.SECONDS),
                    second.get(15, TimeUnit.SECONDS)
            ));
            statuses.sort(Integer::compareTo);
            assertEquals(List.of(200, 409), statuses);
        }
        finally {
            executor.shutdownNow();
        }

        assertEquals(
                1L,
                commitmentRepository.countOverlaps(
                        "V-A201",
                        CommitmentStatus.CONFIRMED,
                        window.start(),
                        window.end()
                )
        );
    }

    @Test
    void concurrentConfirmationOfTheSameApplicationReturnsOneCommitment() throws Exception {
        Instant start = Instant.now().plus(30, ChronoUnit.DAYS);
        Window window = new Window(start, start.plus(2, ChronoUnit.HOURS));
        String activityId = createActivity(
                "Concurrent idempotency activity",
                "V-B205",
                20,
                window
        ).get("id").asText();
        approveOnlyTask(activityId);
        String requestId = UUID.randomUUID().toString();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch startSignal = new CountDownLatch(1);
        try {
            Future<Integer> first = executor.submit(() -> confirmWhenReleased(
                    activityId, requestId, ready, startSignal));
            Future<Integer> second = executor.submit(() -> confirmWhenReleased(
                    activityId, requestId, ready, startSignal));
            if (!ready.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Confirmation workers did not become ready");
            }
            startSignal.countDown();
            assertEquals(200, first.get(15, TimeUnit.SECONDS));
            assertEquals(200, second.get(15, TimeUnit.SECONDS));
        }
        finally {
            executor.shutdownNow();
        }

        assertEquals(
                1L,
                commitmentRepository.countOverlaps(
                        "V-B205",
                        CommitmentStatus.CONFIRMED,
                        window.start(),
                        window.end()
                )
        );
    }

    private int confirmWhenReleased(
            String activityId,
            CountDownLatch ready,
            CountDownLatch startSignal
    ) throws Exception {
        return confirmWhenReleased(activityId, UUID.randomUUID().toString(), ready, startSignal);
    }

    private int confirmWhenReleased(
            String activityId,
            String requestId,
            CountDownLatch ready,
            CountDownLatch startSignal
    ) throws Exception {
        ready.countDown();
        startSignal.await(5, TimeUnit.SECONDS);
        return mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + requestId + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    private void approveOnlyTask(String activityId) throws Exception {
        mockMvc.perform(post("/api/activities/{id}/submit", activityId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")));
        approve(findPendingApproval("VENUE_MANAGER", activityId).get("id").asText());
    }

    private void approve(String taskId) throws Exception {
        mockMvc.perform(post("/api/approvals/{id}/decision", taskId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"comment\":\"ok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applicationStatus", is("APPROVAL_PASSED")));
    }

    private JsonNode findPendingApproval(String role, String activityId) throws Exception {
        String response = mockMvc.perform(get("/api/approvals")
                        .param("assigneeRole", role)
                        .param("status", "PENDING"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        for (JsonNode item : objectMapper.readTree(response)) {
            if (activityId.equals(item.get("applicationId").asText())) {
                return item;
            }
        }
        throw new AssertionError("No pending approval found for activity " + activityId);
    }

    private JsonNode createActivity(
            String title,
            String venueId,
            int participants,
            Window window
    ) throws Exception {
        String body = createBody(title, venueId, participants, window);
        String response = mockMvc.perform(post("/api/activities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("DRAFT")))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response);
    }

    private String createBody(
            String title,
            String venueId,
            int participants,
            Window window
    ) throws Exception {
        return objectMapper.writeValueAsString(new CreatePayload(
                title,
                "LECTURE",
                "club-demo",
                participants,
                "INTERNAL",
                "LOW",
                venueId,
                false,
                window.start(),
                window.end()
        ));
    }

    private Window futureWindow(int days) {
        Instant start = Instant.now().plus(days, ChronoUnit.DAYS);
        return new Window(start, start.plus(2, ChronoUnit.HOURS));
    }

    private static void assertEquals(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("Expected " + expected + " but was " + actual);
        }
    }

    private record Window(Instant start, Instant end) {
    }

    private record CreatePayload(
            String title,
            String activityType,
            String organizerRef,
            int participantCount,
            String openScope,
            String riskLevel,
            String venueId,
            boolean requiresEquipment,
            Instant startAt,
            Instant endAt
    ) {
    }
}

