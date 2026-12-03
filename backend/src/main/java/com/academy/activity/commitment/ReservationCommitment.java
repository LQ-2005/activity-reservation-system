package com.academy.activity.commitment;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(
        name = "reservation_commitment",
        indexes = {
                @Index(name = "idx_commitment_resource_window", columnList = "resourceId,status,startAt,endAt"),
                @Index(name = "idx_commitment_application", columnList = "applicationId")
        }
)
public class ReservationCommitment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true)
    private UUID applicationId;

    @Column(nullable = false)
    private String resourceId;

    @Column(nullable = false)
    private Instant startAt;

    @Column(nullable = false)
    private Instant endAt;

    @Column(nullable = false, unique = true)
    private String requestId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CommitmentStatus status;

    @Column(nullable = false, updatable = false)
    private Instant confirmedAt;

    protected ReservationCommitment() {
    }

    public ReservationCommitment(
            UUID applicationId,
            String resourceId,
            Instant startAt,
            Instant endAt,
            String requestId
    ) {
        this.applicationId = applicationId;
        this.resourceId = resourceId;
        this.startAt = startAt;
        this.endAt = endAt;
        this.requestId = requestId;
        this.status = CommitmentStatus.CONFIRMED;
    }

    @PrePersist
    void onCreate() {
        confirmedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getApplicationId() {
        return applicationId;
    }

    public String getResourceId() {
        return resourceId;
    }

    public Instant getStartAt() {
        return startAt;
    }

    public Instant getEndAt() {
        return endAt;
    }

    public String getRequestId() {
        return requestId;
    }

    public CommitmentStatus getStatus() {
        return status;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }
}

