package com.academy.activity.integration.catalog;

import java.util.List;

public record IdentitySnapshot(
        String userId,
        String displayName,
        List<String> roles,
        String unit
) {
}
