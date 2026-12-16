package com.activityreservation.analytics;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ResourceUsageProjectionService {

    private final JdbcTemplate jdbcTemplate;

    public ResourceUsageProjectionService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public int rebuildRecentDays(int days) {
        int safeDays = Math.max(1, Math.min(days, 365));
        for (int offset = 0; offset < safeDays; offset++) {
            jdbcTemplate.update(
                    """
                    WITH day_bounds AS (
                        SELECT CURRENT_DATE - ?::int AS day
                    ),
                    aggregated AS (
                        SELECT rc.resource_key,
                               count(DISTINCT ra.id) FILTER (
                                   WHERE c.status = 'ACTIVE'
                                     AND a.status IN ('CONFIRMED', 'IN_PROGRESS', 'COMPLETED')
                               ) AS booking_count,
                               COALESCE(sum(ra.quantity) FILTER (
                                   WHERE c.status = 'ACTIVE'
                                     AND a.status IN ('CONFIRMED', 'IN_PROGRESS', 'COMPLETED')
                               ), 0) AS allocated_quantity,
                               COALESCE(sum(
                                   GREATEST(
                                       0,
                                       EXTRACT(EPOCH FROM (
                                           LEAST(ra.ends_at, db.day + 1)
                                           - GREATEST(ra.starts_at, db.day)
                                       )) / 60
                                   )
                               ) FILTER (
                                   WHERE c.status = 'ACTIVE'
                                     AND a.status IN ('CONFIRMED', 'IN_PROGRESS', 'COMPLETED')
                               ), 0)::int AS occupied_minutes,
                               (
                                   SELECT count(*)
                                   FROM equipment_loan l
                                   WHERE l.equipment_key = rc.resource_key
                                     AND l.checked_out_at >= db.day
                                     AND l.checked_out_at < db.day + 1
                               ) AS loan_count,
                               (
                                   SELECT count(*)
                                   FROM equipment_loan l
                                   JOIN equipment_return r ON r.loan_id = l.id
                                   WHERE l.equipment_key = rc.resource_key
                                     AND r.returned_at >= db.day
                                     AND r.returned_at < db.day + 1
                                     AND r.condition_status <> 'GOOD'
                               ) AS exception_count
                        FROM resource_catalog rc
                        CROSS JOIN day_bounds db
                        LEFT JOIN resource_allocations ra
                          ON ra.resource_key = rc.resource_key
                         AND ra.ends_at > db.day
                         AND ra.starts_at < db.day + 1
                        LEFT JOIN resource_commitments c ON c.id = ra.commitment_id
                        LEFT JOIN activity_applications a ON a.id = c.application_id
                        GROUP BY rc.resource_key, db.day
                    )
                    INSERT INTO resource_usage_daily (
                        usage_date, resource_key, booking_count,
                        allocated_quantity, occupied_minutes,
                        loan_count, exception_count, updated_at
                    )
                    SELECT db.day, aggregated.resource_key,
                           aggregated.booking_count,
                           aggregated.allocated_quantity,
                           aggregated.occupied_minutes,
                           aggregated.loan_count,
                           aggregated.exception_count,
                           CURRENT_TIMESTAMP
                    FROM aggregated
                    CROSS JOIN day_bounds db
                    ON CONFLICT (usage_date, resource_key) DO UPDATE SET
                        booking_count = EXCLUDED.booking_count,
                        allocated_quantity = EXCLUDED.allocated_quantity,
                        occupied_minutes = EXCLUDED.occupied_minutes,
                        loan_count = EXCLUDED.loan_count,
                        exception_count = EXCLUDED.exception_count,
                        updated_at = CURRENT_TIMESTAMP
                    """,
                    offset
            );
        }
        return safeDays;
    }
}
