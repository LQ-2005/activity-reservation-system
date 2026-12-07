package com.academy.activity;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.academy.activity.integration.catalog.CampusSource;
import com.academy.activity.integration.mock.FaultMode;
import com.academy.activity.integration.mock.FaultRegistry;
import com.academy.activity.integration.mock.MockCampusGateway;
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
 * Contract test for the integration endpoints other people will consume.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IntegrationApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private FaultRegistry faults;

    @Autowired
    private MockCampusGateway gateway;

    @BeforeEach
    void setUp() {
        faults.reset();
        gateway.syncAll();
    }

    @AfterEach
    void tearDown() {
        faults.reset();
        gateway.syncAll();
    }

    @Test
    @DisplayName("来源状态返回来源系统、版本、同步时间、TTL 与过期标记")
    void sourcesExposeProvenance() throws Exception {
        mockMvc.perform(get("/api/integration/sources"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].source", is("VENUE")))
                .andExpect(jsonPath("$[1].sourceSystem", is("MOCK_CAMPUS")))
                .andExpect(jsonPath("$[1].version", not("")))
                .andExpect(jsonPath("$[1].syncedAt", not("")))
                .andExpect(jsonPath("$[1].ttlSeconds", greaterThan(0)))
                .andExpect(jsonPath("$[1].stale", is(false)));
    }

    @Test
    @DisplayName("切换 STALE 并同步后，来源被标记为过期且版本递增")
    void staleSwitchMarksSourceExpired() throws Exception {
        String before = mockMvc.perform(get("/api/integration/sources"))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(put("/api/integration/faults")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source\":\"VENUE\",\"mode\":\"STALE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode", is("STALE")));

        mockMvc.perform(post("/api/integration/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source\":\"VENUE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].stale", is(true)));

        // Restoring NORMAL resynchronizes immediately, so the data becomes fresh again.
        mockMvc.perform(put("/api/integration/faults")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source\":\"VENUE\",\"mode\":\"NORMAL\"}"))
                .andExpect(status().isOk());

        String after = mockMvc.perform(get("/api/integration/sources"))
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(versionOfVenue(after))
                .isGreaterThan(versionOfVenue(before));
    }

    private int versionOfVenue(String sourcesJson) throws Exception {
        for (var node : objectMapper.readTree(sourcesJson)) {
            if ("VENUE".equals(node.path("source").asText())) {
                return Integer.parseInt(node.path("version").asText().replace("v", ""));
            }
        }
        throw new AssertionError("VENUE source missing from " + sourcesJson);
    }

    @Test
    @DisplayName("非法故障参数返回 400，不会污染开关状态")
    void invalidFaultRequestIsRejected() throws Exception {
        mockMvc.perform(put("/api/integration/faults")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source\":\"NOWHERE\",\"mode\":\"STALE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_SOURCE")));

        mockMvc.perform(put("/api/integration/faults")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"source\":\"VENUE\",\"mode\":\"EXPLODE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("INVALID_FAULT_MODE")));

        org.assertj.core.api.Assertions.assertThat(faults.mode(CampusSource.VENUE))
                .isEqualTo(FaultMode.NORMAL);
    }

    @Test
    @DisplayName("外部场地/设备/身份快照可查询，未知身份返回 404")
    void catalogEndpointsWork() throws Exception {
        mockMvc.perform(get("/api/integration/venues"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id", is("V-A201")));

        mockMvc.perform(get("/api/integration/assets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id", is("E-PROJ-01")));

        mockMvc.perform(get("/api/integration/identity/{id}", "agent-demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]", is("AGENT")));

        mockMvc.perform(get("/api/integration/identity/{id}", "nobody"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("EXTERNAL_IDENTITY_NOT_FOUND")));
    }
}
