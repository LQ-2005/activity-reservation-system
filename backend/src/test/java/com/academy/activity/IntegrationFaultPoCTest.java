package com.academy.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.academy.activity.commitment.CommitmentRepository;
import com.academy.activity.commitment.CommitmentStatus;
import com.academy.activity.integration.catalog.CampusSource;
import com.academy.activity.integration.mock.FaultMode;
import com.academy.activity.integration.mock.FaultRegistry;
import com.academy.activity.integration.mock.MockCampusGateway;
import com.academy.activity.support.FlowDriver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Acceptance for the external-data boundary: an expired, timed-out or
 * conflicting external source must never be able to support a confirmation.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IntegrationFaultPoCTest {

    private static final String VENUE = "V-A201";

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
    @DisplayName("过期外部数据：确认返回 409，活动状态不变，且不写入承诺")
    void expiredExternalDataBlocksConfirmation() throws Exception {
        Instant start = Instant.now().plus(40, ChronoUnit.DAYS);
        UUID activityId = UUID.fromString(
                flow.approvedActivity("Expired snapshot demo", VENUE, 30, start, start.plus(2, ChronoUnit.HOURS)));

        faults.set(CampusSource.VENUE, FaultMode.STALE);
        gateway.sync(CampusSource.VENUE);

        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("EXTERNAL_DATA_EXPIRED")));

        mockMvc.perform(get("/api/activities/{id}", activityId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("APPROVAL_PASSED")));

        assertThat(commitments.findByApplicationIdAndStatus(activityId, CommitmentStatus.CONFIRMED))
                .as("stale external data must not create a commitment")
                .isEmpty();
    }

    @Test
    @DisplayName("重新同步之后，同一申请可以正常确认且只产生一条承诺")
    void resyncRestoresConfirmation() throws Exception {
        Instant start = Instant.now().plus(41, ChronoUnit.DAYS);
        UUID activityId = UUID.fromString(
                flow.approvedActivity("Resync demo", VENUE, 30, start, start.plus(2, ChronoUnit.HOURS)));

        faults.set(CampusSource.VENUE, FaultMode.STALE);
        gateway.sync(CampusSource.VENUE);
        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict());

        faults.set(CampusSource.VENUE, FaultMode.NORMAL);
        gateway.sync(CampusSource.VENUE);

        String requestId = UUID.randomUUID().toString();
        String first = mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId", is(requestId)))
                .andReturn().getResponse().getContentAsString();

        String second = mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + requestId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId", is(requestId)))
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(second).get("id").asText())
                .isEqualTo(objectMapper.readTree(first).get("id").asText());
        assertThat(commitments.findByApplicationIdAndStatus(activityId, CommitmentStatus.CONFIRMED))
                .isPresent();
        assertThat(commitments.findAll().stream()
                .filter(item -> item.getApplicationId().equals(activityId)))
                .hasSize(1);
    }

    @Test
    @DisplayName("外部超时：确认返回 503，活动保持在审批通过，可稍后重试")
    void externalTimeoutBlocksConfirmation() throws Exception {
        Instant start = Instant.now().plus(42, ChronoUnit.DAYS);
        UUID activityId = UUID.fromString(
                flow.approvedActivity("Timeout demo", VENUE, 30, start, start.plus(2, ChronoUnit.HOURS)));

        faults.set(CampusSource.VENUE, FaultMode.TIMEOUT);

        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code", is("EXTERNAL_SOURCE_TIMEOUT")));

        mockMvc.perform(get("/api/activities/{id}", activityId))
                .andExpect(jsonPath("$.status", is("APPROVAL_PASSED")));

        faults.set(CampusSource.VENUE, FaultMode.NORMAL);
        gateway.sync(CampusSource.VENUE);

        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("CONFIRMED")));
    }

    @Test
    @DisplayName("外部冲突：确认返回 409 EXTERNAL_RESERVATION_CONFLICT，不写承诺")
    void externalConflictBlocksConfirmation() throws Exception {
        Instant start = Instant.now().plus(43, ChronoUnit.DAYS);
        UUID activityId = UUID.fromString(
                flow.approvedActivity("External conflict demo", VENUE, 30, start, start.plus(2, ChronoUnit.HOURS)));

        faults.set(CampusSource.VENUE, FaultMode.CONFLICT);

        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code", is("EXTERNAL_RESERVATION_CONFLICT")));

        assertThat(commitments.findByApplicationIdAndStatus(activityId, CommitmentStatus.CONFIRMED))
                .isEmpty();
    }
}
