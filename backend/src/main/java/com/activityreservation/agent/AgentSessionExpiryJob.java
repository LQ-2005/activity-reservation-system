package com.activityreservation.agent;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "app.agent.expiry-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class AgentSessionExpiryJob {

    private final JdbcTemplate jdbcTemplate;

    public AgentSessionExpiryJob(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Scheduled(
            initialDelayString = "${app.agent.initial-delay-ms:15000}",
            fixedDelayString = "${app.agent.sweep-ms:60000}"
    )
    public void expireSessions() {
        jdbcTemplate.update(
                """
                UPDATE agent_planning_session
                SET status = 'EXPIRED',
                    updated_at = CURRENT_TIMESTAMP
                WHERE status = 'ACTIVE'
                  AND expires_at <= CURRENT_TIMESTAMP
                """
        );
        jdbcTemplate.update(
                """
                UPDATE agent_candidate_snapshot
                SET selected = FALSE
                WHERE expires_at <= CURRENT_TIMESTAMP
                  AND selected = TRUE
                """
        );
    }
}
