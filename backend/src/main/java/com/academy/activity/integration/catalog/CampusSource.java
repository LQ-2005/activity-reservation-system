package com.academy.activity.integration.catalog;

/**
 * External campus systems that the reservation platform reads from.
 * All data from these sources is treated as a read-only mirror.
 */
public enum CampusSource {
    IDENTITY,
    VENUE,
    ASSET,
    APPROVAL
}
