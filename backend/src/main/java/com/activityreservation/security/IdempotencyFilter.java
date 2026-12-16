package com.activityreservation.security;

import com.activityreservation.campus.CampusUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

public class IdempotencyFilter extends OncePerRequestFilter {

    private static final String HEADER = "Idempotency-Key";
    private static final Set<String> WRITE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public IdempotencyFilter(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        CampusUser actor = currentActor();
        if (!WRITE_METHODS.contains(request.getMethod())
                || key == null
                || key.isBlank()
                || actor == null) {
            filterChain.doFilter(request, response);
            return;
        }
        key = key.trim();
        if (key.length() > 255) {
            writeError(response, 400, "IDEMPOTENCY_KEY_INVALID", "幂等键长度不能超过 255");
            return;
        }

        byte[] body = request.getInputStream().readAllBytes();
        String operation = truncate(
                request.getMethod() + " " + request.getRequestURI()
                        + (request.getQueryString() == null ? "" : "?" + request.getQueryString()),
                128
        );
        String requestHash = sha256(
                request.getMethod() + "\n" + request.getRequestURI()
                        + "\n" + (request.getQueryString() == null ? "" : request.getQueryString())
                        + "\n" + new String(body, StandardCharsets.UTF_8)
        );

        ReplayResult replay = claimOrReplay(actor.id(), operation, key, requestHash, response);
        if (replay == ReplayResult.WRITTEN) {
            return;
        }
        if (replay == ReplayResult.PROCESSING) {
            writeError(
                    response,
                    409,
                    "IDEMPOTENCY_REQUEST_PROCESSING",
                    "相同请求正在处理中，请稍后重试"
            );
            return;
        }

        HttpServletRequest cachedRequest = new CachedBodyRequest(request, body);
        ContentCachingResponseWrapper cachedResponse = new ContentCachingResponseWrapper(response);
        try {
            filterChain.doFilter(cachedRequest, cachedResponse);
            int status = cachedResponse.getStatus();
            if (status >= 200 && status < 300) {
                byte[] responseBytes = cachedResponse.getContentAsByteArray();
                String responseBody = responseBytes.length == 0
                        ? null
                        : new String(responseBytes, StandardCharsets.UTF_8);
                if (responseBody != null && !isJson(responseBody)) {
                    responseBody = null;
                }
                jdbcTemplate.update(
                        """
                        UPDATE idempotency_record
                        SET response_code = ?,
                            response_body = CAST(? AS jsonb),
                            resource_type = 'HTTP_RESPONSE',
                            expires_at = ?
                        WHERE actor_id = ?
                          AND operation = ?
                          AND idempotency_key = ?
                        """,
                        status,
                        responseBody,
                        Timestamp.from(Instant.now().plus(24, ChronoUnit.HOURS)),
                        actor.id(),
                        operation,
                        key
                );
            } else {
                releaseClaim(actor.id(), operation, key);
            }
            cachedResponse.copyBodyToResponse();
        } catch (Exception exception) {
            releaseClaim(actor.id(), operation, key);
            throw exception;
        }
    }

    private ReplayResult claimOrReplay(
            String actorId,
            String operation,
            String key,
            String requestHash,
            HttpServletResponse response
    ) throws IOException {
        while (true) {
            int inserted = jdbcTemplate.update(
                    """
                    INSERT INTO idempotency_record (
                        actor_id, operation, idempotency_key, request_hash,
                        resource_type, response_code, response_body, created_at, expires_at
                    ) VALUES (?, ?, ?, ?, 'HTTP_RESPONSE', NULL, NULL,
                              CURRENT_TIMESTAMP, ?)
                    ON CONFLICT (actor_id, operation, idempotency_key) DO NOTHING
                    """,
                    actorId,
                    operation,
                    key,
                    requestHash,
                    Timestamp.from(Instant.now().plus(24, ChronoUnit.HOURS))
            );
            if (inserted == 1) {
                return ReplayResult.CLAIMED;
            }
            List<ReplayRow> rows = jdbcTemplate.query(
                    """
                    SELECT request_hash, response_code, response_body::text,
                           expires_at
                    FROM idempotency_record
                    WHERE actor_id = ?
                      AND operation = ?
                      AND idempotency_key = ?
                    """,
                    (resultSet, rowNumber) -> new ReplayRow(
                            resultSet.getString("request_hash"),
                            resultSet.getObject("response_code", Integer.class),
                            resultSet.getString("response_body"),
                            resultSet.getTimestamp("expires_at").toInstant()
                    ),
                    actorId,
                    operation,
                    key
            );
            if (rows.isEmpty()) {
                continue;
            }
            ReplayRow row = rows.get(0);
            if (row.expiresAt().isBefore(Instant.now())) {
                releaseClaim(actorId, operation, key);
                continue;
            }
            if (!requestHash.equals(row.requestHash())) {
                writeError(
                        response,
                        409,
                        "IDEMPOTENCY_KEY_REUSED",
                        "同一幂等键不能用于不同请求"
                );
                return ReplayResult.WRITTEN;
            }
            if (row.responseCode() == null) {
                return ReplayResult.PROCESSING;
            }
            response.setStatus(row.responseCode());
            if (row.responseBody() != null) {
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                response.getWriter().write(row.responseBody());
            }
            return ReplayResult.WRITTEN;
        }
    }

    private void releaseClaim(String actorId, String operation, String key) {
        jdbcTemplate.update(
                """
                DELETE FROM idempotency_record
                WHERE actor_id = ?
                  AND operation = ?
                  AND idempotency_key = ?
                  AND response_code IS NULL
                """,
                actorId,
                operation,
                key
        );
    }

    private void writeError(
            HttpServletResponse response,
            int status,
            String code,
            String message
    ) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(
                response.getWriter(),
                java.util.Map.of(
                        "code", code,
                        "message", message,
                        "timestamp", Instant.now().toString()
                )
        );
    }

    private boolean isJson(String value) {
        try {
            objectMapper.readTree(value);
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    private CampusUser currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof CampusUser user) {
            return user;
        }
        return null;
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot hash idempotent request", exception);
        }
    }

    private String truncate(String value, int length) {
        return value.length() <= length ? value : value.substring(0, length);
    }

    private enum ReplayResult {
        CLAIMED,
        WRITTEN,
        PROCESSING
    }

    private record ReplayRow(
            String requestHash,
            Integer responseCode,
            String responseBody,
            Instant expiresAt
    ) {
    }

    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        private CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public boolean isFinished() {
                    return input.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    // The request body is already buffered in memory.
                }

                @Override
                public int read() {
                    return input.read();
                }

                @Override
                public int read(byte[] bytes, int offset, int length) {
                    return input.read(bytes, offset, length);
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(
                    new InputStreamReader(getInputStream(), StandardCharsets.UTF_8)
            );
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
