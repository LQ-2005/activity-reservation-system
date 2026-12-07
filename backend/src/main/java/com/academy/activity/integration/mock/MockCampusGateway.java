package com.academy.activity.integration.mock;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.academy.activity.common.BusinessException;
import com.academy.activity.integration.catalog.AssetSnapshot;
import com.academy.activity.integration.catalog.CampusSource;
import com.academy.activity.integration.catalog.IdentitySnapshot;
import com.academy.activity.integration.catalog.SourceSnapshot;
import com.academy.activity.integration.catalog.VenueSnapshot;
import com.academy.activity.integration.guard.SourceFreshnessPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Stand-in for the four real campus systems. It produces deterministic data so
 * demos and tests are repeatable, and it honours the fault switches.
 *
 * <p>The gateway never writes to the reservation domain. It only publishes a
 * read-only mirror plus its provenance.</p>
 */
@Component
public class MockCampusGateway {

    public static final String SOURCE_SYSTEM = "MOCK_CAMPUS";

    private final FaultRegistry faults;
    private final SourceFreshnessPolicy freshness;

    private final Map<CampusSource, Instant> syncedAt = new EnumMap<>(CampusSource.class);
    private final Map<CampusSource, Integer> versions = new EnumMap<>(CampusSource.class);

    private final List<VenueSnapshot> venues = List.of(
            new VenueSnapshot("V-A201", "A201 多功能厅", 80, "AVAILABLE"),
            new VenueSnapshot("V-B205", "B205 报告厅", 160, "AVAILABLE"),
            new VenueSnapshot("V-C301", "C301 研讨室", 40, "MAINTENANCE")
    );

    private final List<AssetSnapshot> assets = List.of(
            new AssetSnapshot("E-PROJ-01", "投影仪 P1-021", "AVAILABLE"),
            new AssetSnapshot("E-AUDIO-01", "音响套装 A2", "MAINTENANCE")
    );

    private final List<IdentitySnapshot> identities = List.of(
            new IdentitySnapshot("club-demo", "学生社团演示账号", List.of("STUDENT", "ORGANIZER"), "学生社团联合会"),
            new IdentitySnapshot("agent-demo", "预约助手 Agent", List.of("AGENT"), "信息化办公室"),
            new IdentitySnapshot("venue-manager", "场地管理员", List.of("VENUE_MANAGER"), "后勤保障部")
    );

    public MockCampusGateway(FaultRegistry faults, SourceFreshnessPolicy freshness) {
        this.faults = faults;
        this.freshness = freshness;
        for (CampusSource source : CampusSource.values()) {
            syncedAt.put(source, Instant.now());
            versions.put(source, 1);
        }
    }

    /**
     * Pull one source again. Contains the only place where a fault mode can
     * change what the platform observes during a synchronization.
     */
    public synchronized void sync(CampusSource source) {
        requireReachable(source);
        Duration ttl = freshness.ttl();
        Instant instant = faults.mode(source) == FaultMode.STALE
                ? Instant.now().minus(ttl.multipliedBy(3))
                : Instant.now();
        syncedAt.put(source, instant);
        versions.merge(source, 1, Integer::sum);
    }

    public synchronized void syncAll() {
        for (CampusSource source : CampusSource.values()) {
            sync(source);
        }
    }

    public void requireReachable(CampusSource source) {
        if (faults.mode(source) == FaultMode.TIMEOUT) {
            throw new BusinessException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "EXTERNAL_SOURCE_TIMEOUT",
                    "External source did not answer before the timeout: " + source
            );
        }
    }

    public synchronized SourceSnapshot snapshot(CampusSource source) {
        return new SourceSnapshot(
                source,
                SOURCE_SYSTEM,
                "v" + versions.getOrDefault(source, 0),
                syncedAt.get(source),
                freshness.ttl()
        );
    }

    public List<SourceSnapshot> snapshots() {
        return List.of(
                snapshot(CampusSource.IDENTITY),
                snapshot(CampusSource.VENUE),
                snapshot(CampusSource.ASSET),
                snapshot(CampusSource.APPROVAL)
        );
    }

    public List<VenueSnapshot> venues() {
        requireReachable(CampusSource.VENUE);
        return venues;
    }

    public Optional<VenueSnapshot> venue(String venueId) {
        return venues.stream().filter(venue -> venue.id().equals(venueId)).findFirst();
    }

    public List<AssetSnapshot> assets() {
        requireReachable(CampusSource.ASSET);
        return assets;
    }

    public List<IdentitySnapshot> identities() {
        requireReachable(CampusSource.IDENTITY);
        return identities;
    }

    public Optional<IdentitySnapshot> identity(String userId) {
        return identities.stream().filter(identity -> identity.userId().equals(userId)).findFirst();
    }
}
