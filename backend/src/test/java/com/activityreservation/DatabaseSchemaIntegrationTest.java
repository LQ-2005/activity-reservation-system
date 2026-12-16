package com.activityreservation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class DatabaseSchemaIntegrationTest {

    private static final Set<String> EXPECTED_TABLES = Set.of(
            "activity_applications", "campus_source", "campus_course",
            "activity_change_request",
            "activity_status_history",
            "activity_template",
            "activity_template_resource",
            "agent_candidate_snapshot",
            "agent_conversation_message",
            "agent_planning_session",
            "approval_task_history",
            "approval_tasks",
            "auth_account",
            "auth_session",
            "booking_rule",
            "booking_rule_snapshot",
            "campus_door_permission",
            "campus_user_projection",
            "campus_user_resource_scope",
            "campus_user_role",
            "change_request_item",
            "check_in_record",
            "equipment_asset",
            "equipment_loan",
            "equipment_maintenance",
            "equipment_return",
            "idempotency_record",
            "notification_outbox",
            "operation_audit",
            "resource_allocations",
            "resource_catalog",
            "resource_commitments",
            "resource_demands",
            "resource_locks",
            "resource_usage_daily",
            "user_notification",
            "waitlist_match",
            "waitlist_request",
            "waitlist_resource_need"
    );

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void providesAllBusinessTablesAndCriticalConstraints() {
        List<String> tables = jdbcTemplate.queryForList(
                """
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                  AND table_name <> 'flyway_schema_history'
                """,
                String.class
        );
        assertThat(tables).containsExactlyInAnyOrderElementsOf(EXPECTED_TABLES);

        Integer foreignKeyCount = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM pg_constraint
                WHERE connamespace = 'public'::regnamespace
                  AND contype = 'f'
                """,
                Integer.class
        );
        assertThat(foreignKeyCount).isNotNull().isGreaterThanOrEqualTo(32);

        Integer activeCommitmentIndex = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM pg_indexes
                WHERE schemaname = 'public'
                  AND indexname = 'ux_resource_commitments_active_application'
                """,
                Integer.class
        );
        assertThat(activeCommitmentIndex).isEqualTo(1);

        Integer appliedMigration = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM flyway_schema_history
                WHERE version = '5' AND success = true
                """,
                Integer.class
        );
        assertThat(appliedMigration).isEqualTo(1);

        Integer appliedChangeMigration = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM flyway_schema_history
                WHERE version = '6' AND success = true
                """,
                Integer.class
        );
        assertThat(appliedChangeMigration).isEqualTo(1);

        Integer appliedNotificationMigration = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM flyway_schema_history
                WHERE version = '7' AND success = true
                """,
                Integer.class
        );
        assertThat(appliedNotificationMigration).isEqualTo(1);

        Integer appliedChangeHistoryMigration = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM flyway_schema_history
                WHERE version = '8' AND success = true
                """,
                Integer.class
        );
        assertThat(appliedChangeHistoryMigration).isEqualTo(1);

        Integer appliedAdminMigration = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM flyway_schema_history
                WHERE version = '9' AND success = true
                """,
                Integer.class
        );
        assertThat(appliedAdminMigration).isEqualTo(1);

        Integer appliedAgentConversationMigration = jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM flyway_schema_history
                WHERE version = '10' AND success = true
                """,
                Integer.class
        );
        assertThat(appliedAgentConversationMigration).isEqualTo(1);

        Integer equipmentAssetCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM equipment_asset",
                Integer.class
        );
        assertThat(equipmentAssetCount).isGreaterThanOrEqualTo(300);

        Integer venueCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM resource_catalog WHERE resource_type = 'VENUE'",
                Integer.class
        );
        Integer equipmentCount = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM resource_catalog WHERE resource_type = 'EQUIPMENT'",
                Integer.class
        );
        assertThat(venueCount).isGreaterThanOrEqualTo(30);
        assertThat(equipmentCount).isGreaterThanOrEqualTo(30);

        Integer resourcesWithoutImages = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM resource_catalog
                WHERE image_url IS NULL OR image_url = ''
                """,
                Integer.class
        );
        assertThat(resourcesWithoutImages).isZero();

        Integer venuesWithoutOpeningHours = jdbcTemplate.queryForObject(
                """
                SELECT count(*)
                FROM resource_catalog
                WHERE resource_type = 'VENUE'
                  AND (opening_time IS NULL OR closing_time IS NULL)
                """,
                Integer.class
        );
        assertThat(venuesWithoutOpeningHours).isZero();
    }
}
