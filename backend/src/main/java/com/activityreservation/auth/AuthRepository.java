package com.activityreservation.auth;

import com.activityreservation.campus.CampusUser;
import com.activityreservation.domain.ActorRole;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AuthRepository {

    private final JdbcTemplate jdbcTemplate;

    public AuthRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<AccountRow> findAccount(String username) {
        return jdbcTemplate.query(
                        """
                        SELECT user_id, username, password_hash, enabled,
                               failed_attempts, locked_until
                        FROM auth_account
                        WHERE lower(username) = lower(?)
                        """,
                        (resultSet, rowNumber) -> accountRow(resultSet),
                        username
                )
                .stream()
                .findFirst();
    }

    public boolean accountExists(String username) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM auth_account WHERE lower(username) = lower(?)",
                Integer.class,
                username
        );
        return count != null && count > 0;
    }

    public void createAccount(String userId, String username, String passwordHash) {
        jdbcTemplate.update(
                """
                INSERT INTO auth_account (user_id, username, password_hash)
                VALUES (?, ?, ?)
                """,
                userId,
                username,
                passwordHash
        );
    }

    public void createCampusUser(
            String userId,
            String displayName,
            String department
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO campus_user_projection (
                    user_id, display_name, department, role, active
                ) VALUES (?, ?, ?, 'ACTIVITY_OWNER', TRUE)
                """,
                userId,
                displayName,
                department
        );
        jdbcTemplate.update(
                """
                INSERT INTO campus_user_role (user_id, role)
                VALUES (?, 'ACTIVITY_OWNER')
                """,
                userId
        );
    }

    public void recordFailedLogin(String userId, int failedAttempts, Instant lockedUntil) {
        jdbcTemplate.update(
                """
                UPDATE auth_account
                SET failed_attempts = ?,
                    locked_until = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ?
                """,
                failedAttempts,
                lockedUntil == null ? null : OffsetDateTime.ofInstant(lockedUntil, ZoneOffset.UTC),
                userId
        );
    }

    public void recordSuccessfulLogin(String userId) {
        jdbcTemplate.update(
                """
                UPDATE auth_account
                SET failed_attempts = 0,
                    locked_until = NULL,
                    last_login_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ?
                """,
                userId
        );
    }

    public void createSession(
            UUID sessionId,
            String userId,
            String tokenHash,
            String clientInfo,
            Instant expiresAt
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO auth_session (
                    id, user_id, token_hash, client_info, expires_at
                ) VALUES (?, ?, ?, ?, ?)
                """,
                sessionId,
                userId,
                tokenHash,
                clientInfo,
                OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC)
                );
    }

    public Optional<AuthenticatedSession> findActiveSession(String tokenHash) {
        return jdbcTemplate.query(
                        """
                        SELECT s.id AS session_id, s.expires_at,
                               p.user_id, p.display_name, p.department, p.role
                        FROM auth_session s
                        JOIN auth_account a ON a.user_id = s.user_id
                        JOIN campus_user_projection p ON p.user_id = s.user_id
                        WHERE s.token_hash = ?
                          AND s.revoked_at IS NULL
                          AND s.expires_at > CURRENT_TIMESTAMP
                          AND a.enabled = TRUE
                          AND p.active = TRUE
                        """,
                        (resultSet, rowNumber) -> new SessionRow(
                                resultSet.getObject("session_id", UUID.class),
                                resultSet.getString("user_id"),
                                resultSet.getString("display_name"),
                                resultSet.getString("department"),
                                ActorRole.valueOf(resultSet.getString("role")),
                                resultSet.getObject("expires_at", OffsetDateTime.class).toInstant()
                        ),
                        tokenHash
                )
                .stream()
                .findFirst()
                .map(row -> {
                    jdbcTemplate.update(
                            """
                            UPDATE auth_session
                            SET last_seen_at = CURRENT_TIMESTAMP
                            WHERE id = ?
                              AND last_seen_at < CURRENT_TIMESTAMP - INTERVAL '5 minutes'
                            """,
                            row.sessionId()
                    );
                    return new AuthenticatedSession(
                            row.sessionId(),
                            new CampusUser(
                                    row.userId(),
                                    row.displayName(),
                                    row.role(),
                                    row.department(),
                                    scopes(row.userId()),
                                    roles(row.userId())
                            ),
                            row.expiresAt()
                    );
                });
    }

    public void revokeSession(UUID sessionId) {
        jdbcTemplate.update(
                """
                UPDATE auth_session
                SET revoked_at = CURRENT_TIMESTAMP
                WHERE id = ? AND revoked_at IS NULL
                """,
                sessionId
        );
    }

    public List<CampusUser> listUsers() {
        return jdbcTemplate.query(
                """
                SELECT user_id, display_name, department, role
                FROM campus_user_projection
                WHERE active = TRUE
                ORDER BY display_name
                """,
                (resultSet, rowNumber) -> new UserRow(
                        resultSet.getString("user_id"),
                        resultSet.getString("display_name"),
                        resultSet.getString("department"),
                        ActorRole.valueOf(resultSet.getString("role"))
                )
        ).stream()
                .map(this::toCampusUser)
                .toList();
    }

    public Optional<CampusUser> findUser(String userId) {
        return jdbcTemplate.query(
                        """
                        SELECT user_id, display_name, department, role
                        FROM campus_user_projection
                        WHERE user_id = ? AND active = TRUE
                        """,
                        (resultSet, rowNumber) -> new UserRow(
                                resultSet.getString("user_id"),
                                resultSet.getString("display_name"),
                                resultSet.getString("department"),
                                ActorRole.valueOf(resultSet.getString("role"))
                        ),
                        userId
                )
                .stream()
                .findFirst()
                .map(this::toCampusUser);
    }

    private CampusUser toCampusUser(UserRow row) {
        return new CampusUser(
                row.userId(),
                row.displayName(),
                row.role(),
                row.department(),
                scopes(row.userId()),
                roles(row.userId())
        );
    }

    private List<String> scopes(String userId) {
        return jdbcTemplate.queryForList(
                """
                SELECT resource_key
                FROM campus_user_resource_scope
                WHERE user_id = ?
                ORDER BY resource_key
                """,
                String.class,
                userId
        );
    }

    private List<ActorRole> roles(String userId) {
        List<ActorRole> roles = jdbcTemplate.queryForList(
                """
                SELECT role
                FROM campus_user_role
                WHERE user_id = ?
                ORDER BY role
                """,
                String.class,
                userId
        ).stream().map(ActorRole::valueOf).toList();
        if (roles.isEmpty()) {
            return List.of(ActorRole.ACTIVITY_OWNER);
        }
        return roles;
    }

    private AccountRow accountRow(ResultSet resultSet) throws SQLException {
        OffsetDateTime lockedUntil = resultSet.getObject("locked_until", OffsetDateTime.class);
        return new AccountRow(
                resultSet.getString("user_id"),
                resultSet.getString("username"),
                resultSet.getString("password_hash"),
                resultSet.getBoolean("enabled"),
                resultSet.getInt("failed_attempts"),
                lockedUntil == null ? null : lockedUntil.toInstant()
        );
    }

    public record AccountRow(
            String userId,
            String username,
            String passwordHash,
            boolean enabled,
            int failedAttempts,
            Instant lockedUntil
    ) {
    }

    public record AuthenticatedSession(
            UUID sessionId,
            CampusUser user,
            Instant expiresAt
    ) {
    }

    private record SessionRow(
            UUID sessionId,
            String userId,
            String displayName,
            String department,
            ActorRole role,
            Instant expiresAt
    ) {
    }

    private record UserRow(
            String userId,
            String displayName,
            String department,
            ActorRole role
    ) {
    }
}
