package com.academy.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import com.academy.activity.commitment.CommitmentRepository;
import com.academy.activity.commitment.CommitmentStatus;
import com.academy.activity.support.FlowDriver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Proves the agent cannot write anything: at the HTTP boundary, in its declared
 * endpoints, and in its dependencies on write-capable services.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AgentBoundaryTest {

    private static final String AGENT = "AGENT";

    /** Services and repositories that can mutate reservation state. */
    private static final Set<String> WRITE_CAPABLE_TYPES = Set.of(
            "ActivityService",
            "ApprovalService",
            "CommitmentService",
            "ResourceService",
            "ActivityRepository",
            "ApprovalTaskRepository",
            "CommitmentRepository",
            "EntityManager"
    );

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CommitmentRepository commitments;

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    private FlowDriver flow;

    @BeforeEach
    void setUp() {
        flow = new FlowDriver(mockMvc, objectMapper);
    }

    @Test
    @DisplayName("Agent 不能创建活动")
    void agentCannotCreateActivity() throws Exception {
        mockMvc.perform(post("/api/activities")
                        .header("X-Actor-Role", AGENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"agent attempt\",\"activityType\":\"LECTURE\","
                                + "\"organizerRef\":\"agent\",\"participantCount\":10,"
                                + "\"openScope\":\"INTERNAL\",\"riskLevel\":\"LOW\","
                                + "\"venueId\":\"V-A201\",\"requiresEquipment\":false,"
                                + "\"startAt\":\"2027-01-05T10:00:00Z\",\"endAt\":\"2027-01-05T12:00:00Z\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("AGENT_WRITE_FORBIDDEN")));
    }

    @Test
    @DisplayName("Agent 不能提交申请")
    void agentCannotSubmitActivity() throws Exception {
        Instant start = Instant.now().plus(44, ChronoUnit.DAYS);
        String activityId = flow.createActivity("Agent submit demo", "V-A201", 20, start,
                start.plus(1, ChronoUnit.HOURS));

        mockMvc.perform(post("/api/activities/{id}/submit", activityId)
                        .header("X-Actor-Role", AGENT))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("AGENT_WRITE_FORBIDDEN")));

        mockMvc.perform(get("/api/activities/{id}", activityId))
                .andExpect(jsonPath("$.status", is("DRAFT")));
    }

    @Test
    @DisplayName("Agent 不能审批、也不能整单确认")
    void agentCannotApproveOrConfirm() throws Exception {
        Instant start = Instant.now().plus(45, ChronoUnit.DAYS);
        String activityId = flow.createActivity("Agent confirm demo", "V-A201", 20, start,
                start.plus(1, ChronoUnit.HOURS));
        flow.submit(activityId);

        String taskId = null;
        for (var task : flow.pendingApprovals("VENUE_MANAGER")) {
            if (activityId.equals(task.path("applicationId").asText())) {
                taskId = task.get("id").asText();
            }
        }
        assertThat(taskId).as("pending venue approval for the demo activity").isNotNull();
        mockMvc.perform(post("/api/approvals/{id}/decision", taskId)
                        .header("X-Actor-Role", AGENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"comment\":\"agent says ok\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("AGENT_WRITE_FORBIDDEN")));

        flow.approveAll(activityId);

        mockMvc.perform(post("/api/activities/{id}/confirm", activityId)
                        .header("X-Actor-Role", AGENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code", is("AGENT_WRITE_FORBIDDEN")));

        assertThat(commitments.findByApplicationIdAndStatus(
                UUID.fromString(activityId), CommitmentStatus.CONFIRMED))
                .isEmpty();
    }

    @Test
    @DisplayName("Agent 的只读规划端点仍然可用")
    void agentPlanningEndpointStillWorks() throws Exception {
        mockMvc.perform(post("/api/agent/plan")
                        .header("X-Actor-Role", AGENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"技术讲座，需要投影仪\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode", is("DRAFT_ONLY")))
                .andExpect(jsonPath("$.candidates.length()", greaterThan(0)));
    }

    @Test
    @DisplayName("agent 包只暴露只读端点：唯一非 GET 端点是 /api/agent/plan")
    void agentPackageExposesNoWriteEndpoint() {
        Set<String> writePaths = new TreeSet<>();
        for (var entry : handlerMapping.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = entry.getKey();
            if (!"com.academy.activity.agent".equals(entry.getValue().getBeanType().getPackageName())) {
                continue;
            }
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            boolean readOnly = !methods.isEmpty()
                    && methods.stream().allMatch(method ->
                            method == RequestMethod.GET || method == RequestMethod.HEAD || method == RequestMethod.OPTIONS);
            if (!readOnly) {
                writePaths.addAll(info.getPatternValues());
            }
        }
        assertThat(writePaths).containsExactly("/api/agent/plan");
    }

    @Test
    @DisplayName("agent 包不依赖任何可写服务或写仓储")
    void agentPackageDoesNotDependOnWriteServices() throws IOException, ClassNotFoundException {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] resources = resolver.getResources("classpath*:com/academy/activity/agent/*.class");
        assertThat(resources).as("agent package classes").isNotEmpty();

        Set<String> violations = new TreeSet<>();
        for (Resource resource : resources) {
            String path = resource.getURL().getPath();
            String className = path.substring(path.indexOf("com/academy/activity/agent/"))
                    .replace('/', '.')
                    .replace(".class", "");
            Class<?> type = Class.forName(className);
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                for (Class<?> parameter : constructor.getParameterTypes()) {
                    if (WRITE_CAPABLE_TYPES.contains(parameter.getSimpleName())) {
                        violations.add(className + " constructor depends on " + parameter.getSimpleName());
                    }
                }
            }
            for (Field field : type.getDeclaredFields()) {
                if (WRITE_CAPABLE_TYPES.contains(field.getType().getSimpleName())) {
                    violations.add(className + " field depends on " + field.getType().getSimpleName());
                }
            }
        }
        assertThat(violations).isEmpty();
        assertThat(resources.length).isGreaterThanOrEqualTo(4);
    }
}
