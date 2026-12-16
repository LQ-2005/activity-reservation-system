package com.activityreservation.auth;

import com.activityreservation.campus.CampusUser;
import com.activityreservation.common.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int LOCK_MINUTES = 15;

    private final AuthRepository authRepository;
    private final PasswordEncoder passwordEncoder;
    private final SecureRandom secureRandom = new SecureRandom();
    private final long sessionHours;

    public AuthService(
            AuthRepository authRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.auth.session-hours}") long sessionHours
    ) {
        this.authRepository = authRepository;
        this.passwordEncoder = passwordEncoder;
        this.sessionHours = sessionHours;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public AuthDtos.LoginResponse login(
            AuthDtos.LoginRequest request,
            String clientInfo
    ) {
        AuthRepository.AccountRow account = authRepository.findAccount(request.username().trim())
                .orElseThrow(this::invalidCredentials);

        if (!account.enabled()) {
            throw new BusinessException("ACCOUNT_DISABLED", "账号不可用", HttpStatus.UNAUTHORIZED);
        }
        if (account.lockedUntil() != null && account.lockedUntil().isAfter(Instant.now())) {
            throw new BusinessException(
                    "ACCOUNT_LOCKED",
                    "登录失败次数过多，请稍后再试",
                    HttpStatus.TOO_MANY_REQUESTS
            );
        }
        if (!passwordEncoder.matches(request.password(), account.passwordHash())) {
            int failedAttempts = account.failedAttempts() + 1;
            Instant lockedUntil = failedAttempts >= MAX_FAILED_ATTEMPTS
                    ? Instant.now().plus(LOCK_MINUTES, ChronoUnit.MINUTES)
                    : null;
            authRepository.recordFailedLogin(account.userId(), failedAttempts, lockedUntil);
            throw invalidCredentials();
        }

        return startSession(account, clientInfo);
    }

    @Transactional
    public AuthDtos.LoginResponse register(
            AuthDtos.RegisterRequest request,
            String clientInfo
    ) {
        String username = request.username().trim().toLowerCase();
        if (authRepository.accountExists(username)) {
            throw new BusinessException(
                    "USERNAME_TAKEN",
                    "该用户名已被使用",
                    HttpStatus.CONFLICT
            );
        }
        String userId = "u-" + UUID.randomUUID().toString().replace("-", "");
        String department = request.department() == null || request.department().isBlank()
                ? "校园活动用户"
                : request.department().trim();
        authRepository.createCampusUser(userId, request.displayName().trim(), department);
        authRepository.createAccount(
                userId,
                username,
                passwordEncoder.encode(request.password())
        );
        AuthRepository.AccountRow account = authRepository.findAccount(username)
                .orElseThrow(() -> new IllegalStateException("Newly created account could not be loaded"));
        return startSession(account, clientInfo);
    }

    private AuthDtos.LoginResponse startSession(
            AuthRepository.AccountRow account,
            String clientInfo
    ) {
        Instant expiresAt = Instant.now().plus(sessionHours, ChronoUnit.HOURS);
        String accessToken = newToken();
        UUID sessionId = UUID.randomUUID();
        authRepository.createSession(
                sessionId,
                account.userId(),
                tokenHash(accessToken),
                truncate(clientInfo, 500),
                expiresAt
        );
        authRepository.recordSuccessfulLogin(account.userId());

        CampusUser user = authRepository.findActiveSession(tokenHash(accessToken))
                .orElseThrow(() -> new IllegalStateException("Newly created session could not be loaded"))
                .user();
        return new AuthDtos.LoginResponse(accessToken, "Bearer", expiresAt, user);
    }

    @Transactional
    public Optional<AuthRepository.AuthenticatedSession> authenticate(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return Optional.empty();
        }
        return authRepository.findActiveSession(tokenHash(accessToken));
    }

    @Transactional
    public void logout(UUID sessionId) {
        authRepository.revokeSession(sessionId);
    }

    public CampusUser requireUser(String userId) {
        return authRepository.listUsers().stream()
                .filter(user -> user.id().equals(userId))
                .findFirst()
                .orElseThrow(() -> new BusinessException(
                        "USER_NOT_FOUND",
                        "用户不存在",
                        HttpStatus.NOT_FOUND
                ));
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String tokenHash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private BusinessException invalidCredentials() {
        return new BusinessException(
                "INVALID_CREDENTIALS",
                "用户名或密码错误",
                HttpStatus.UNAUTHORIZED
        );
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
