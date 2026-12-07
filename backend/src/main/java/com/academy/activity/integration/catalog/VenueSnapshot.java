package com.academy.activity.integration.catalog;

/**
 * Venue as reported by the external venue system. The availability value is an
 * external string on purpose: external codes must not leak into domain enums.
 */
public record VenueSnapshot(
        String id,
        String name,
        Integer capacity,
        String availability
) {
}
