package com.activityreservation;

import com.activityreservation.agent.AgentDtos;
import com.activityreservation.agent.RemoteAgentModelClient;
import com.activityreservation.booking.BookingRuleService;
import com.activityreservation.campus.CampusGateway;
import com.activityreservation.catalog.ResourceCatalogService;
import com.activityreservation.common.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class RemoteAgentModelClientTest {

    @Autowired
    private CampusGateway campusGateway;

    @Autowired
    private BookingRuleService bookingRuleService;

    @Autowired
    private ResourceCatalogService catalogService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RemoteAgentModelClient configuredClient;

    @Test
    void callsOpenAiCompatibleEndpointAndParsesStructuredConditions() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8
            ));
            String content = """
                    {"reply":"已将参与人数调整为40人，并保留投影仪需求。",
                     "conditions":{
                       "date":"2027-01-10","startsAt":"14:00","endsAt":"16:00",
                       "participants":40,"preferredVenueCode":"A201",
                       "equipment":[{"code":"projector","quantity":1}]
                     }}
                    """;
            String response = objectMapper.writeValueAsString(Map.of(
                    "choices", List.of(Map.of(
                            "message", Map.of("content", content)
                    ))
            ));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add(
                    "Content-Type",
                    "application/json"
            );
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            RemoteAgentModelClient client = new RemoteAgentModelClient(
                    campusGateway,
                    bookingRuleService,
                    catalogService,
                    objectMapper,
                    baseUrl,
                    "test-secret",
                    "remote-test-model",
                    5
            );
            AgentDtos.ExtractedConditions current = new AgentDtos.ExtractedConditions(
                    LocalDate.of(2027, 1, 10),
                    LocalTime.of(14, 0),
                    LocalTime.of(16, 0),
                    30,
                    null,
                    List.of()
            );
            var result = client.interpret(
                    "人数改成40人，需要投影仪1台",
                    current,
                    List.of(
                            new AgentDtos.ConversationMessage("USER", "2027-01-10下午两点到四点"),
                            new AgentDtos.ConversationMessage("ASSISTANT", "请补充参与人数和设备需求。")
                    )
            );
            assertThat(authorization.get()).isEqualTo("Bearer test-secret");
            assertThat(result.model()).isEqualTo("remote-test-model");
            assertThat(result.reply()).contains("40人");
            assertThat(result.conditions().participants()).isEqualTo(40);
            assertThat(result.conditions().preferredVenueCode()).isEqualTo("A201");
            assertThat(result.conditions().equipment())
                    .extracting(item -> item.code())
                    .containsExactly("projector");
            JsonNode messages = objectMapper.readTree(requestBody.get()).path("messages");
            assertThat(messages.size()).isEqualTo(2);
            assertThat(messages.get(0).path("content").asText())
                    .contains("当前活动规划")
                    .contains("\"participants\":30")
                    .contains("2027-01-10")
                    .contains("请补充参与人数");
            assertThat(messages.get(1).path("role").asText()).isEqualTo("user");
            assertThat(messages.get(1).path("content").asText())
                    .contains("人数改成40人");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsUnconfiguredModelInsteadOfFallingBackToLocalRules() {
        RemoteAgentModelClient client = new RemoteAgentModelClient(
                campusGateway,
                bookingRuleService,
                catalogService,
                objectMapper,
                "",
                "",
                "",
                5
        );
        assertThat(client.hasRemoteConfiguration()).isFalse();
        assertThatThrownBy(() -> client.interpret("明天下午两点，40人"))
                .isInstanceOf(BusinessException.class)
                .satisfies(exception -> {
                    BusinessException failure = (BusinessException) exception;
                    assertThat(failure.code()).isEqualTo("REMOTE_MODEL_NOT_CONFIGURED");
                    assertThat(failure.getMessage()).contains("尚未配置");
                });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AGENT_API_KEY", matches = ".+")
    void callsConfiguredLiveRemoteModel() {
        assertThat(configuredClient.hasRemoteConfiguration()).isTrue();
        RemoteAgentModelClient.RemoteInterpretation result =
                configuredClient.interpret("2027-01-10 14点到16点，40人，需要投影仪1台");
        assertThat(result.conditions().date()).isNotNull();
        assertThat(result.conditions().startsAt()).isNotNull();
        assertThat(result.conditions().endsAt()).isNotNull();
    }
}
