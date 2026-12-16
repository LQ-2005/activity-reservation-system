package com.activityreservation.activity;

import com.activityreservation.domain.ResourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "resource_demands")
public class ResourceDemandEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false)
    private ActivityApplicationEntity application;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ResourceType resourceType;

    @Column(nullable = false)
    private String resourceCode;

    @Column(nullable = false)
    private String resourceKey;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false)
    private LocalDateTime startsAt;

    @Column(nullable = false)
    private LocalDateTime endsAt;

    protected ResourceDemandEntity() {
    }

    public ResourceDemandEntity(
            ResourceType resourceType,
            String resourceCode,
            int quantity,
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
        this.id = UUID.randomUUID();
        this.resourceType = resourceType;
        this.resourceCode = resourceCode;
        this.resourceKey = resourceType.name() + ":" + resourceCode;
        this.quantity = quantity;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
    }

    void attachTo(ActivityApplicationEntity application) {
        this.application = application;
    }

    public UUID getId() {
        return id;
    }

    public ResourceType getResourceType() {
        return resourceType;
    }

    public String getResourceCode() {
        return resourceCode;
    }

    public String getResourceKey() {
        return resourceKey;
    }

    public int getQuantity() {
        return quantity;
    }

    public LocalDateTime getStartsAt() {
        return startsAt;
    }

    public LocalDateTime getEndsAt() {
        return endsAt;
    }
}
