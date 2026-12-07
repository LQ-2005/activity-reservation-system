package com.academy.activity.integration.catalog;

import java.time.Duration;
import java.time.Instant;

/**
 * Provenance of one external dataset: which system produced it, which version
 * the platform has mirrored, when it was synchronized and how long it stays
 * trustworthy.
 */
public record SourceSnapshot(
        CampusSource source,
        String sourceSystem,
        String version,
        Instant syncedAt,
        Duration ttl
) {

    public Instant expiresAt() {
        return syncedAt.plus(ttl);
    }
}
