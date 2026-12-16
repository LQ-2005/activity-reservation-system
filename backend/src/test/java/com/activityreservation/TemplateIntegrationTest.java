package com.activityreservation;

import com.activityreservation.domain.ResourceType;
import com.activityreservation.template.TemplateDtos;
import com.activityreservation.template.TemplateService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TemplateIntegrationTest {

    @Autowired
    private TemplateService templateService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createsUsesAndDisablesTemplateWithoutCreatingBooking() {
        long applicationsBefore = countApplications();
        TemplateDtos.TemplateView template = templateService.create(
                "u-student-001",
                new TemplateDtos.CreateTemplateRequest(
                        "社团活动常用模板",
                        "使用 A202 和投影仪。",
                        40,
                        10,
                        10,
                        List.of(
                                new TemplateDtos.ResourceRequest(
                                        ResourceType.VENUE,
                                        "A202",
                                        1
                                ),
                                new TemplateDtos.ResourceRequest(
                                        ResourceType.EQUIPMENT,
                                        "projector",
                                        1
                                )
                        )
                )
        );
        assertThat(template.active()).isTrue();
        assertThat(template.usageCount()).isZero();
        assertThat(template.resources())
                .extracting(TemplateDtos.TemplateResourceView::resourceKey)
                .containsExactlyInAnyOrder("VENUE:A202", "EQUIPMENT:projector");

        TemplateDtos.TemplateView used = templateService.use(
                "u-student-001",
                template.id()
        );
        assertThat(used.usageCount()).isEqualTo(1);
        assertThat(countApplications()).isEqualTo(applicationsBefore);
        assertThat(templateService.mine("u-student-001"))
                .anyMatch(item -> item.id().equals(template.id()));

        templateService.deactivate("u-student-001", template.id());
        assertThat(templateService.mine("u-student-001"))
                .noneMatch(item -> item.id().equals(template.id()));
        assertThatThrownBy(() -> templateService.use("u-student-001", template.id()))
                .hasMessageContaining("已停用");
        assertThat(jdbcTemplate.queryForObject(
                """
                SELECT count(*) FROM operation_audit
                WHERE action = 'ACTIVITY_TEMPLATE_USED'
                  AND aggregate_id = ?
                """,
                Integer.class,
                template.id()
        )).isEqualTo(1);
    }

    private long countApplications() {
        Long count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM activity_applications",
                Long.class
        );
        return count == null ? 0 : count;
    }
}
