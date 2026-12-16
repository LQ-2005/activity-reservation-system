package com.activityreservation.commitment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "resource_locks")
public class ResourceLockEntity {

    @Id
    @Column(nullable = false)
    private String resourceKey;

    @Version
    private long entityVersion;

    protected ResourceLockEntity() {
    }

    public ResourceLockEntity(String resourceKey) {
        this.resourceKey = resourceKey;
    }

    public String getResourceKey() {
        return resourceKey;
    }
}
