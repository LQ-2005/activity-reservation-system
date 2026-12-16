package com.activityreservation.commitment;

import com.activityreservation.domain.CommitmentStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "resource_commitments")
public class ResourceCommitmentEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID applicationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CommitmentStatus status;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant releasedAt;

    @OneToMany(mappedBy = "commitment", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ResourceAllocationEntity> allocations = new ArrayList<>();

    protected ResourceCommitmentEntity() {
    }

    public ResourceCommitmentEntity(UUID applicationId) {
        this.id = UUID.randomUUID();
        this.applicationId = applicationId;
        this.status = CommitmentStatus.ACTIVE;
        this.createdAt = Instant.now();
    }

    public void addAllocation(ResourceAllocationEntity allocation) {
        allocation.attachTo(this);
        allocations.add(allocation);
    }

    public void release() {
        status = CommitmentStatus.RELEASED;
        releasedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getApplicationId() {
        return applicationId;
    }

    public CommitmentStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getReleasedAt() {
        return releasedAt;
    }

    public List<ResourceAllocationEntity> getAllocations() {
        return allocations;
    }
}
