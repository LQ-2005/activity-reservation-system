package com.academy.activity.integration.guard;

import com.academy.activity.common.BusinessException;
import com.academy.activity.integration.catalog.CampusSource;
import com.academy.activity.integration.catalog.SourceSnapshot;
import com.academy.activity.integration.catalog.VenueSnapshot;
import com.academy.activity.integration.mock.FaultMode;
import com.academy.activity.integration.mock.FaultRegistry;
import com.academy.activity.integration.mock.MockCampusGateway;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Boundary check in front of final confirmation. It answers one question:
 * "may this reservation rely on the mirrored external data right now?"
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>external timeout      -> 503 EXTERNAL_SOURCE_TIMEOUT (retryable, nothing written)</li>
 *   <li>external conflict     -> 409 EXTERNAL_RESERVATION_CONFLICT</li>
 *   <li>stale/expired mirror  -> 409 EXTERNAL_DATA_EXPIRED</li>
 *   <li>venue unknown to mirror -> 404 EXTERNAL_VENUE_NOT_FOUND</li>
 * </ul>
 */
@Component
public class ExternalDataGuard {

    private final FaultRegistry faults;
    private final MockCampusGateway gateway;
    private final SourceFreshnessPolicy freshness;

    public ExternalDataGuard(
            FaultRegistry faults,
            MockCampusGateway gateway,
            SourceFreshnessPolicy freshness
    ) {
        this.faults = faults;
        this.gateway = gateway;
        this.freshness = freshness;
    }

    public void assertConfirmable(String venueId) {
        FaultMode mode = faults.mode(CampusSource.VENUE);
        gateway.requireReachable(CampusSource.VENUE);

        if (mode == FaultMode.CONFLICT) {
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "EXTERNAL_RESERVATION_CONFLICT",
                    "The external venue system reports " + venueId + " as already occupied"
            );
        }

        SourceSnapshot snapshot = gateway.snapshot(CampusSource.VENUE);
        if (mode == FaultMode.STALE || !freshness.isFresh(snapshot)) {
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "EXTERNAL_DATA_EXPIRED",
                    "External venue data " + snapshot.version() + " synced at " + snapshot.syncedAt()
                            + " is stale; synchronize before confirming"
            );
        }

        VenueSnapshot venue = gateway.venue(venueId).orElseThrow(() -> new BusinessException(
                HttpStatus.NOT_FOUND,
                "EXTERNAL_VENUE_NOT_FOUND",
                "Venue " + venueId + " is not present in the external venue snapshot"
        ));

        if (!"AVAILABLE".equalsIgnoreCase(venue.availability())) {
            throw new BusinessException(
                    HttpStatus.CONFLICT,
                    "EXTERNAL_VENUE_UNAVAILABLE",
                    "The external venue system reports " + venueId + " as " + venue.availability()
            );
        }
    }
}
