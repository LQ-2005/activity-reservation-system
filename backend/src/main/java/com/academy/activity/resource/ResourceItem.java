package com.academy.activity.resource;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "resource_item")
public class ResourceItem {

    @Id
    private String id;
    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ResourceType resourceType;
    private Integer capacity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ResourceStatus status;
    @Column(nullable = false)
    private String sourceSystem;
    @Column(nullable = false)
    private String sourceVersion;
    @Column(nullable = false)
    private Instant capturedAt;

    protected ResourceItem() {
    }

    public ResourceItem(
            String id,
            String name,
            ResourceType resourceType,
            Integer capacity,
            ResourceStatus status,
            String sourceSystem,
            String sourceVersion,
            Instant capturedAt
    ) {
        this.id = id;
        this.name = name;
        this.resourceType = resourceType;
        this.capacity = capacity;
        this.status = status;
        this.sourceSystem = sourceSystem;
        this.sourceVersion = sourceVersion;
        this.capturedAt = capturedAt;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public ResourceType getResourceType() {
        return resourceType;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public ResourceStatus getStatus() {
        return status;
    }

    public String getSourceSystem() {
        return sourceSystem;
    }

    public String getSourceVersion() {
        return sourceVersion;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }
}

