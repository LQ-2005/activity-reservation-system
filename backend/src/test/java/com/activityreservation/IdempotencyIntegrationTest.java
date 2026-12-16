package com.activityreservation;

import com.activityreservation.campus.CampusUser;
import com.activityreservation.domain.ActorRole;
import com.activityreservation.security.IdempotencyFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class IdempotencyIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void replaysSameResponseAndRejectsKeyReuseWithDifferentRequest() throws Exception {
        CampusUser actor = new CampusUser(
                "u-student-001",
                "林晓",
                ActorRole.ACTIVITY_OWNER,
                "学生社团联合会",
                List.of(),
                List.of(ActorRole.ACTIVITY_OWNER)
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        actor,
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_ACTIVITY_OWNER"))
                )
        );
        IdempotencyFilter filter = new IdempotencyFilter(jdbcTemplate, objectMapper);
        AtomicInteger executions = new AtomicInteger();
        var chain = (jakarta.servlet.FilterChain) (request, response) -> {
            executions.incrementAndGet();
            jakarta.servlet.http.HttpServletResponse httpResponse =
                    (jakarta.servlet.http.HttpServletResponse) response;
            httpResponse.setStatus(200);
            httpResponse.setContentType("application/json");
            httpResponse.setCharacterEncoding(StandardCharsets.UTF_8.name());
            httpResponse.getWriter().write("{\"result\":\"created\"}");
        };

        MockHttpServletRequest first = request("{\"value\":1}", "key-repeat-1");
        MockHttpServletResponse firstResponse = new MockHttpServletResponse();
        filter.doFilter(first, firstResponse, chain);

        MockHttpServletRequest second = request("{\"value\":1}", "key-repeat-1");
        MockHttpServletResponse secondResponse = new MockHttpServletResponse();
        filter.doFilter(second, secondResponse, chain);

        assertThat(executions).hasValue(1);
        assertThat(secondResponse.getStatus()).isEqualTo(200);
        assertThat(objectMapper.readTree(secondResponse.getContentAsString()))
                .isEqualTo(objectMapper.readTree("{\"result\":\"created\"}"));

        MockHttpServletRequest different = request("{\"value\":2}", "key-repeat-1");
        MockHttpServletResponse rejected = new MockHttpServletResponse();
        filter.doFilter(different, rejected, chain);
        assertThat(executions).hasValue(1);
        assertThat(rejected.getStatus()).isEqualTo(409);
        assertThat(rejected.getContentAsString()).contains("IDEMPOTENCY_KEY_REUSED");
    }

    private MockHttpServletRequest request(String body, String key) {
        MockHttpServletRequest request = new MockHttpServletRequest(
                "POST",
                "/api/test-idempotency"
        );
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        request.addHeader("Idempotency-Key", key);
        return request;
    }
}
