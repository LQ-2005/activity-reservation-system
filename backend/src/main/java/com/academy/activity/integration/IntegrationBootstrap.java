package com.academy.activity.integration;

import com.academy.activity.integration.mock.MockCampusGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Every process start publishes a fresh copy of all mock sources, so the happy
 * path works out of the box and every run starts from a known state.
 */
@Component
public class IntegrationBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IntegrationBootstrap.class);

    private final MockCampusGateway gateway;

    public IntegrationBootstrap(MockCampusGateway gateway) {
        this.gateway = gateway;
    }

    @Override
    public void run(ApplicationArguments args) {
        gateway.syncAll();
        gateway.snapshots().forEach(snapshot -> log.info(
                "external source {} mirrored as {} at {} (ttl {})",
                snapshot.source(),
                snapshot.version(),
                snapshot.syncedAt(),
                snapshot.ttl()
        ));
    }
}
