package com.academy.activity.integration.guard;

import java.time.Duration;
import java.time.Instant;

import com.academy.activity.integration.catalog.SourceSnapshot;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Decides whether a mirrored external dataset is still trustworthy.
 * The TTL is configurable so the demo can use a short window.
 */
@Component
public class SourceFreshnessPolicy {

    private final Duration ttl;

    public SourceFreshnessPolicy(@Value("${integration.snapshot.ttl:PT10M}") Duration ttl) {
        this.ttl = ttl;
    }

    public Duration ttl() {
        return ttl;
    }

    public boolean isFresh(SourceSnapshot snapshot) {
        return isFresh(snapshot.syncedAt());
    }

    public boolean isFresh(Instant syncedAt) {
        return syncedAt.plus(ttl).isAfter(Instant.now());
    }
}
