package com.academy.activity.activity;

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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(
        name = "activity_application",
        indexes = {
                @Index(name = "idx_activity_status_start", columnList = "status,startAt"),
                @Index(name = "idx_activity_organizer", columnList = "organizerRef")
        }
)
public class ActivityApplication {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ActivityType activityType;

    @Column(nullable = false)
    private String organizerRef;

    @Column(nullable = false)
    private Integer participantCount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OpenScope openScope;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RiskLevel riskLevel;

    @Column(nullable = false)
    private String venueId;

    @Column(nullable = false)
    private boolean requiresEquipment;

    @Column(nullable = false)
    private Instant startAt;

    @Column(nullable = false)
    private Instant endAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ActivityStatus status;

    @Column(nullable = false)
    private String policySnapshot;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected ActivityApplication() {
    }

    public ActivityApplication(
            String title,
            ActivityType activityType,
            String organizerRef,
            Integer participantCount,
            OpenScope openScope,
            RiskLevel riskLevel,
            String venueId,
            boolean requiresEquipment,
            Instant startAt,
            Instant endAt
    ) {
        this.title = title;
        this.activityType = activityType;
        this.organizerRef = organizerRef;
        this.participantCount = participantCount;
        this.openScope = openScope;
        this.riskLevel = riskLevel;
        this.venueId = venueId;
        this.requiresEquipment = requiresEquipment;
        this.startAt = startAt;
        this.endAt = endAt;
        this.status = ActivityStatus.DRAFT;
        this.policySnapshot = "approval-policy-v1";
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public ActivityType getActivityType() {
        return activityType;
    }

    public String getOrganizerRef() {
        return organizerRef;
    }

    public Integer getParticipantCount() {
        return participantCount;
    }

    public OpenScope getOpenScope() {
        return openScope;
    }

    public RiskLevel getRiskLevel() {
        return riskLevel;
    }

    public String getVenueId() {
        return venueId;
    }

    public boolean isRequiresEquipment() {
        return requiresEquipment;
    }

    public Instant getStartAt() {
        return startAt;
    }

    public Instant getEndAt() {
        return endAt;
    }

    public ActivityStatus getStatus() {
        return status;
    }

    public void setStatus(ActivityStatus status) {
        this.status = status;
    }

    public void updateDetails(
            String title,
            ActivityType activityType,
            String organizerRef,
            Integer participantCount,
            OpenScope openScope,
            RiskLevel riskLevel,
            String venueId,
            boolean requiresEquipment,
            Instant startAt,
            Instant endAt
    ) {
        this.title = title;
        this.activityType = activityType;
        this.organizerRef = organizerRef;
        this.participantCount = participantCount;
        this.openScope = openScope;
        this.riskLevel = riskLevel;
        this.venueId = venueId;
        this.requiresEquipment = requiresEquipment;
        this.startAt = startAt;
        this.endAt = endAt;
    }

    public String getPolicySnapshot() {
        return policySnapshot;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}

