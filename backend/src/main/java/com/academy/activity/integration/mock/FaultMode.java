package com.academy.activity.integration.mock;

/**
 * Fault injection modes for one external source. They exist so the demo can
 * force the failure paths on purpose instead of waiting for a real outage.
 */
public enum FaultMode {
    /** External data is current. */
    NORMAL,
    /** External data is older than the freshness policy allows. */
    STALE,
    /** The external system does not answer in time. */
    TIMEOUT,
    /** The external system reports the venue as already occupied. */
    CONFLICT
}
