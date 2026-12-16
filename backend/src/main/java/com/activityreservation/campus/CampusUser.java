package com.activityreservation.campus;

import com.activityreservation.domain.ActorRole;

import java.util.List;

public record CampusUser(
        String id,
        String name,
        ActorRole role,
        String department,
        List<String> managedResourceKeys,
        List<ActorRole> roles
) {
    public boolean hasRole(ActorRole expected) {
        return roles.contains(expected) || role == expected;
    }

    public boolean canManage(String resourceKey) {
        String prefix = resourceKey.contains(":")
                ? resourceKey.substring(0, resourceKey.indexOf(':') + 1) + "*"
                : resourceKey;
        return hasRole(ActorRole.SYSTEM_ADMIN)
                || managedResourceKeys.contains("*")
                || managedResourceKeys.contains(resourceKey)
                || managedResourceKeys.contains(prefix);
    }
}
