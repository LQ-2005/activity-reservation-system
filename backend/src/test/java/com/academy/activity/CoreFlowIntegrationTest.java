package com.academy.activity;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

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
class CoreFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void completesTheCoreFlow() throws Exception {
        Instant start = Instant.now().plus(2, ChronoUnit.DAYS);
        Instant end = start.plus(2, ChronoUnit.HOURS);
        String createBody = objectMapper.writeValueAsString(new CreatePayload(
                "Campus technology lecture",
                "LECTURE",
                "club-demo",
                60,
                "CAMPUS",
                "MEDIUM",
                "V-A201",
                true,
                start,
                end
        ));

        String createJson = mockMvc.perform(post("/api/activities")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("DRAFT")))
                .andReturn().getResponse().getContentAsString();
        String activityId = objectMapper.readTree(createJson).get("id").asText();

        mockMvc.perform(post("/api/activities/{id}/submit", activityId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")));

        List<String> roles = List.of("VENUE_MANAGER", "EQUIPMENT_MANAGER", "SECURITY_MANAGER");
        for (String role : roles) {
            String approvalsJson = mockMvc.perform(get("/api/approvals")
                            .param("assigneeRole", role)
                            .param("status", "PENDING"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            JsonNode approvals = objectMapper.readTree(approvalsJson);
            String taskId = approvals.get(0).get("id").asText();
            mockMvc.perform(post("/api/approvals/{id}/decision", taskId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"decision\":\"APPROVED\",\"comment\":\"ok\"}"))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/activities/{id}", activityId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("APPROVAL_PASSED")));

        String requestId = UUID.randomUUID().toString();
        String confirmBody = "{\"requestId\":\"" + requestId + "\"}";
        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId", is(requestId)));

        mockMvc.perform(get("/api/activities/{id}", activityId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("CONFIRMED")));

        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId", is(requestId)));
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

