package com.academy.activity.integration;

import java.time.Instant;
import java.util.List;

import com.academy.activity.common.BusinessException;
import com.academy.activity.integration.catalog.AssetSnapshot;
import com.academy.activity.integration.catalog.CampusSource;
import com.academy.activity.integration.catalog.IdentitySnapshot;
import com.academy.activity.integration.catalog.VenueSnapshot;
import com.academy.activity.integration.guard.SourceFreshnessPolicy;
import com.academy.activity.integration.mock.FaultMode;
import com.academy.activity.integration.mock.FaultRegistry;
import com.academy.activity.integration.mock.MockCampusGateway;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operational surface of the integration layer: what has been mirrored, how old
 * it is, and which failure the demo should produce next.
 */
@RestController
@RequestMapping("/api/integration")
public class IntegrationController {

    private final MockCampusGateway gateway;
    private final FaultRegistry faults;
    private final SourceFreshnessPolicy freshness;

    public IntegrationController(
            MockCampusGateway gateway,
            FaultRegistry faults,
            SourceFreshnessPolicy freshness
    ) {
        this.gateway = gateway;
        this.faults = faults;
        this.freshness = freshness;
    }

    @GetMapping("/sources")
    public List<SourceStatusResponse> sources() {
        return gateway.snapshots().stream()
                .map(snapshot -> new SourceStatusResponse(
                        snapshot.source(),
                        snapshot.sourceSystem(),
                        snapshot.version(),
                        snapshot.syncedAt(),
                        snapshot.expiresAt(),
                        snapshot.ttl().toSeconds(),
                        !freshness.isFresh(snapshot)
                ))
                .toList();
    }

    @PostMapping("/sync")
    public List<SourceStatusResponse> sync(@RequestBody(required = false) SyncRequest request) {
        if (request == null || request.source() == null || request.source().isBlank()) {
            gateway.syncAll();
        } else {
            gateway.sync(parseSource(request.source()));
        }
        return sources();
    }

    @GetMapping("/faults")
    public List<FaultStatusResponse> faults() {
        return faults.snapshot().entrySet().stream()
                .map(entry -> new FaultStatusResponse(entry.getKey(), entry.getValue()))
                .toList();
    }

    @PutMapping("/faults")
    public FaultStatusResponse setFault(@Valid @RequestBody FaultRequest request) {
        CampusSource source = parseSource(request.source());
        FaultMode mode = parseMode(request.mode());
        faults.set(source, mode);
        if (mode == FaultMode.NORMAL) {
            gateway.sync(source);
        }
        return new FaultStatusResponse(source, mode);
    }

    @GetMapping("/venues")
    public List<VenueSnapshot> venues() {
        return gateway.venues();
    }

    @GetMapping("/assets")
    public List<AssetSnapshot> assets() {
        return gateway.assets();
    }

    @GetMapping("/identity/{userId}")
    public IdentitySnapshot identity(@PathVariable String userId) {
        return gateway.identity(userId).orElseThrow(() -> new BusinessException(
                HttpStatus.NOT_FOUND,
                "EXTERNAL_IDENTITY_NOT_FOUND",
                "Identity " + userId + " is not present in the external identity snapshot"
        ));
    }

    private CampusSource parseSource(String value) {
        try {
            return CampusSource.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_SOURCE",
                    "Unknown external source: " + value
            );
        }
    }

    private FaultMode parseMode(String value) {
        try {
            return FaultMode.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_FAULT_MODE",
                    "Unknown fault mode: " + value
            );
        }
    }

    public record SourceStatusResponse(
            CampusSource source,
            String sourceSystem,
            String version,
            Instant syncedAt,
            Instant expiresAt,
            long ttlSeconds,
            boolean stale
    ) {
    }

    public record FaultStatusResponse(CampusSource source, FaultMode mode) {
    }

    public record SyncRequest(String source) {
    }

    public record FaultRequest(
            @NotBlank String source,
            @NotBlank String mode
    ) {
    }
}
