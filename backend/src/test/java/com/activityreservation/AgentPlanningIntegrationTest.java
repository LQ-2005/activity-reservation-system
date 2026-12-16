package com.activityreservation;

import com.activityreservation.agent.AgentDtos;
import com.activityreservation.agent.AgentPlanningService;
import com.activityreservation.agent.RemoteAgentModelClient;
import com.activityreservation.planning.PlanningDtos;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AgentPlanningIntegrationTest {

    @Autowired
    private AgentPlanningService agentPlanningService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockBean
    private RemoteAgentModelClient remoteModelClient;

    @Test
    void updatesTheSameConversationRecomputesSnapshotsAndSelectsCandidate() {
        LocalDate date = LocalDate.now().plusDays(60);
        String firstMessage = "我想在下周日办一场社团活动";
        String followUp = "时间改到14点到16点，40人，需要投影仪1台和无线话筒2支";
        when(remoteModelClient.interpret(eq(firstMessage), isNull(), anyList()))
                .thenReturn(
                new RemoteAgentModelClient.RemoteInterpretation(
                        new AgentDtos.ExtractedConditions(
                                null,
                                null,
                                null,
                                null,
                                null,
                                List.of()
                        ),
                        "请补充活动日期、时间和预计人数。",
                        "remote-test-model"
                )
        );
        when(remoteModelClient.interpret(
                eq(followUp),
                org.mockito.ArgumentMatchers.any(),
                anyList()
        )).thenReturn(
                new RemoteAgentModelClient.RemoteInterpretation(
                        new AgentDtos.ExtractedConditions(
                                date,
                                LocalTime.of(14, 0),
                                LocalTime.of(16, 0),
                                40,
                                null,
                                List.of(
                                        new PlanningDtos.EquipmentRequirement("projector", 1),
                                        new PlanningDtos.EquipmentRequirement(
                                                "wireless-microphone",
                                                2
                                        )
                                )
                        ),
                        "已将时间调整为14点到16点，并保留40人及设备需求。",
                        "remote-test-model"
                )
        );
        when(remoteModelClient.modeLabel()).thenReturn("REMOTE_MODEL:remote-test-model");
        long applicationsBefore = countApplications();

        AgentDtos.PlanResponse first = agentPlanningService.plan(
                "u-student-001",
                null,
                firstMessage
        );
        assertThat(first.complete()).isFalse();
        assertThat(first.reply()).contains("请补充");
        assertThat(first.candidates()).isEmpty();
        assertThat(first.sessionId()).isNotNull();

        AgentDtos.PlanResponse followUpResponse = agentPlanningService.plan(
                "u-student-001",
                first.sessionId(),
                followUp
        );
        assertThat(followUpResponse.sessionId()).isEqualTo(first.sessionId());
        assertThat(followUpResponse.complete()).isTrue();
        assertThat(followUpResponse.questions()).isEmpty();
        assertThat(followUpResponse.mode()).isEqualTo("REMOTE_MODEL:remote-test-model");
        assertThat(followUpResponse.conditions().date()).isEqualTo(date);
        assertThat(followUpResponse.conditions().participants()).isEqualTo(40);
        assertThat(followUpResponse.conditions().equipment())
                .extracting(item -> item.code())
                .containsExactlyInAnyOrder("projector", "wireless-microphone");
        assertThat(followUpResponse.candidates()).isNotEmpty();
        assertThat(jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM agent_conversation_message WHERE session_id = ?
                """,
                Integer.class,
                first.sessionId()
        )).isEqualTo(4);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AgentDtos.ConversationMessage>> historyCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(remoteModelClient).interpret(
                eq(followUp),
                org.mockito.ArgumentMatchers.any(),
                historyCaptor.capture()
        );
        assertThat(historyCaptor.getValue())
                .extracting(AgentDtos.ConversationMessage::role)
                .containsExactly("USER", "ASSISTANT");

        AgentDtos.CandidateView candidate = followUpResponse.candidates().stream()
                .filter(AgentDtos.CandidateView::eligible)
                .findFirst()
                .orElseThrow();
        jdbcTemplate.update("UPDATE resource_catalog SET active=false WHERE resource_key=?", candidate.venueKey());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> agentPlanningService.select(
                "u-student-001", followUpResponse.sessionId(), candidate.snapshotId()))
                .hasMessageContaining("可用性已变化");
        assertThat(jdbcTemplate.queryForObject("SELECT selected FROM agent_candidate_snapshot WHERE id=?",
                Boolean.class, candidate.snapshotId())).isFalse();
        jdbcTemplate.update("UPDATE resource_catalog SET active=true WHERE resource_key=?", candidate.venueKey());
        AgentDtos.SelectionResponse selected = agentPlanningService.select(
                "u-student-001",
                followUpResponse.sessionId(),
                candidate.snapshotId()
        );
        assertThat(selected.candidate().venueKey()).isEqualTo(candidate.venueKey());
        assertThat(countApplications()).isEqualTo(applicationsBefore);
        assertThat(jdbcTemplate.queryForObject(
                """
                SELECT status FROM agent_planning_session WHERE id = ?
                """,
                String.class,
                followUpResponse.sessionId()
        )).isEqualTo("CONVERTED");
        assertThat(jdbcTemplate.queryForObject(
                """
                SELECT selected FROM agent_candidate_snapshot WHERE id = ?
                """,
                Boolean.class,
                candidate.snapshotId()
        )).isTrue();
    }

    @Test
    void asksClarifyingQuestionsWhenRequiredConditionsAreMissing() {
        String message = "请帮我推荐一个适合社团活动的场地";
        when(remoteModelClient.interpret(eq(message), isNull(), anyList())).thenReturn(
                new RemoteAgentModelClient.RemoteInterpretation(
                        new AgentDtos.ExtractedConditions(
                                null,
                                null,
                                null,
                                null,
                                null,
                                List.of()
                        ),
                        "请补充活动日期、时间和预计人数。",
                        "remote-test-model"
                )
        );
        when(remoteModelClient.modeLabel()).thenReturn("REMOTE_MODEL:remote-test-model");
        AgentDtos.PlanResponse response = agentPlanningService.plan(
                "u-student-001",
                null,
                message
        );
        assertThat(response.complete()).isFalse();
        assertThat(response.mode()).isEqualTo("REMOTE_MODEL:remote-test-model");
        assertThat(response.questions()).hasSizeGreaterThanOrEqualTo(3);
        assertThat(response.candidates()).isEmpty();
    }

    private long countApplications() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM activity_applications",
                Long.class
        );
        return count == null ? 0 : count;
    }
}
