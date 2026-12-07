package com.academy.activity.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Test helper that walks the public API instead of calling services directly,
 * so every test exercises the same path a user or the demo script does.
 */
public class FlowDriver {

    public static final List<String> APPROVAL_ROLES =
            List.of("VENUE_MANAGER", "EQUIPMENT_MANAGER", "SECURITY_MANAGER");

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;

    public FlowDriver(MockMvc mockMvc, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
    }

    public String createActivity(String title, String venueId, int participants, Instant start, Instant end)
            throws Exception {
        return createActivity(title, venueId, participants, "MEDIUM", start, end, true);
    }

    public String createActivity(
            String title,
            String venueId,
            int participants,
            String riskLevel,
            Instant start,
            Instant end,
            boolean equipment
    ) throws Exception {
        CreatePayload payload = new CreatePayload(
                title,
                "LECTURE",
                "club-demo",
                participants,
                "CAMPUS",
                riskLevel,
                venueId,
                equipment,
                start,
                end
        );
        String json = mockMvc.perform(post("/api/activities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(payload)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asText();
    }

    public void submit(String activityId) throws Exception {
        mockMvc.perform(post("/api/activities/{id}/submit", activityId))
                .andExpect(status().isOk());
    }

    public JsonNode pendingApprovals(String role) throws Exception {
        String json = mockMvc.perform(get("/api/approvals")
                        .param("assigneeRole", role)
                        .param("status", "PENDING"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json);
    }

    public void approveAll(String activityId) throws Exception {
        for (String role : APPROVAL_ROLES) {
            for (JsonNode task : pendingApprovals(role)) {
                boolean sameActivity = activityId.equals(task.path("applicationId").asText());
                boolean pending = "PENDING".equals(task.path("status").asText());
                if (sameActivity && pending) {
                    mockMvc.perform(post("/api/approvals/{id}/decision", task.get("id").asText())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"decision\":\"APPROVED\",\"comment\":\"ok\"}"))
                            .andExpect(status().isOk());
                }
            }
        }
    }

    /** Create, submit and approve, leaving the activity in {@code APPROVAL_PASSED}. */
    public String approvedActivity(String title, String venueId, int participants, Instant start, Instant end)
            throws Exception {
        String activityId = createActivity(title, venueId, participants, start, end);
        submit(activityId);
        approveAll(activityId);
        return activityId;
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
