package com.academy.activity.integration.mock;

import java.util.EnumMap;
import java.util.Map;

import com.academy.activity.integration.catalog.CampusSource;
import org.springframework.stereotype.Component;

/**
 * In-memory fault switch board. Every external source can be degraded
 * independently; the default is {@link FaultMode#NORMAL}.
 */
@Component
public class FaultRegistry {

    private final Map<CampusSource, FaultMode> modes = new EnumMap<>(CampusSource.class);

    public synchronized FaultMode mode(CampusSource source) {
        return modes.getOrDefault(source, FaultMode.NORMAL);
    }

    public synchronized void set(CampusSource source, FaultMode mode) {
        if (mode == FaultMode.NORMAL) {
            modes.remove(source);
        } else {
            modes.put(source, mode);
        }
    }

    public synchronized void reset() {
        modes.clear();
    }

    public synchronized Map<CampusSource, FaultMode> snapshot() {
        Map<CampusSource, FaultMode> copy = new EnumMap<>(CampusSource.class);
        for (CampusSource source : CampusSource.values()) {
            copy.put(source, mode(source));
        }
        return copy;
    }
}
