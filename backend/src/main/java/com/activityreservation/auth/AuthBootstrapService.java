package com.activityreservation.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class AuthBootstrapService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AuthBootstrapService.class);

    private final AuthRepository authRepository;
    private final PasswordEncoder passwordEncoder;
    private final boolean bootstrapEnabled;
    private final String demoPassword;

    public AuthBootstrapService(
            AuthRepository authRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.auth.bootstrap-enabled}") boolean bootstrapEnabled,
            @Value("${app.auth.demo-password}") String demoPassword
    ) {
        this.authRepository = authRepository;
        this.passwordEncoder = passwordEncoder;
        this.bootstrapEnabled = bootstrapEnabled;
        this.demoPassword = demoPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!bootstrapEnabled) {
            return;
        }
        List<SeedAccount> accounts = List.of(
                new SeedAccount("student", "u-student-001"),
                new SeedAccount("venue", "u-venue-approver-001"),
                new SeedAccount("equipment", "u-equipment-admin-001"),
                new SeedAccount("admin", "u-admin-001")
        );
        for (SeedAccount seed : accounts) {
            if (!authRepository.accountExists(seed.username())) {
                authRepository.createAccount(
                        seed.userId(),
                        seed.username(),
                        passwordEncoder.encode(demoPassword)
                );
                log.info("Bootstrap login account created: {}", seed.username());
            }
        }
    }

    private record SeedAccount(String username, String userId) {
    }
}
