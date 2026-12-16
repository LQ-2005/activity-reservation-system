package com.activityreservation.approval;

import com.activityreservation.domain.ActorRole;
import com.activityreservation.domain.ApprovalStatus;
import com.activityreservation.domain.ResourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "approval_tasks")
public class ApprovalTaskEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID applicationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ResourceType resourceType;

    @Column(nullable = false)
    private String resourceKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ActorRole requiredRole;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApprovalStatus status;

    private String decidedBy;
    private String basis = "资源审批";

    public String getBasis() { return basis; }
    public ApprovalTaskEntity basedOn(String basis) {
        this.basis = basis;
        return this;
    }

    @Column(length = 1000)
    private String reason;

    @Column(nullable = false)
    private int payloadVersion;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant decidedAt;

    @Version
    private long entityVersion;

    protected ApprovalTaskEntity() {
    }

    public ApprovalTaskEntity(
            UUID applicationId,
            ResourceType resourceType,
            String resourceKey,
            ActorRole requiredRole,
            int payloadVersion
    ) {
        this.id = UUID.randomUUID();
        this.applicationId = applicationId;
        this.resourceType = resourceType;
        this.resourceKey = resourceKey;
        this.requiredRole = requiredRole;
        this.status = ApprovalStatus.PENDING;
        this.payloadVersion = payloadVersion;
        this.createdAt = Instant.now();
    }

    public void decide(ApprovalStatus status, String decidedBy, String reason) {
        this.status = status;
        this.decidedBy = decidedBy;
        this.reason = reason;
        this.decidedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getApplicationId() {
        return applicationId;
    }

    public ResourceType getResourceType() {
        return resourceType;
    }

    public String getResourceKey() {
        return resourceKey;
    }

    public ActorRole getRequiredRole() {
        return requiredRole;
    }

    public ApprovalStatus getStatus() {
        return status;
    }

    public String getDecidedBy() {
        return decidedBy;
    }

    public String getReason() {
        return reason;
    }

    public int getPayloadVersion() {
        return payloadVersion;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}
