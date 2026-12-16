package com.activityreservation.commitment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "resource_allocations")
public class ResourceAllocationEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "commitment_id", nullable = false)
    private ResourceCommitmentEntity commitment;

    @Column(nullable = false)
    private String resourceKey;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false)
    private LocalDateTime startsAt;

    @Column(nullable = false)
    private LocalDateTime endsAt;

    protected ResourceAllocationEntity() {
    }

    public ResourceAllocationEntity(
            String resourceKey,
            int quantity,
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
        this.id = UUID.randomUUID();
        this.resourceKey = resourceKey;
        this.quantity = quantity;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
    }

    void attachTo(ResourceCommitmentEntity commitment) {
        this.commitment = commitment;
    }

    public UUID getId() {
        return id;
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
