package com.activityreservation;

import com.activityreservation.analytics.ResourceUsageProjectionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ResourceUsageProjectionIntegrationTest {

    @Autowired
    private ResourceUsageProjectionService projectionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void rebuildsDailyUsageFromBookingLoanAndReturnFacts() {
        assertThat(projectionService.rebuildRecentDays(3)).isEqualTo(3);
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM resource_usage_daily WHERE usage_date >= CURRENT_DATE - 2",
                Integer.class
        );
        assertThat(count).isGreaterThanOrEqualTo(60);
        Map<String, Object> sample = jdbcTemplate.queryForMap(
                """
                SELECT booking_count, allocated_quantity,
                       occupied_minutes, loan_count, exception_count
                FROM resource_usage_daily
                ORDER BY usage_date DESC, resource_key
                LIMIT 1
                """
        );
        assertThat(((Number) sample.get("booking_count")).intValue()).isGreaterThanOrEqualTo(0);
        assertThat(((Number) sample.get("allocated_quantity")).intValue()).isGreaterThanOrEqualTo(0);
        assertThat(((Number) sample.get("occupied_minutes")).intValue()).isGreaterThanOrEqualTo(0);
    }
}
