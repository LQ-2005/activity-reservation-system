package com.activityreservation.activity;

import com.activityreservation.domain.ApplicationStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "activity_applications")
public class ActivityApplicationEntity {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String ownerId;

    @Enumerated(EnumType.STRING)
    private ActivityDtos.ActivityType activityType = ActivityDtos.ActivityType.OTHER;
    @Enumerated(EnumType.STRING)
    private ActivityDtos.OpenScope openScope = ActivityDtos.OpenScope.INTERNAL;
    @Enumerated(EnumType.STRING)
    private ActivityDtos.RiskLevel riskLevel = ActivityDtos.RiskLevel.LOW;
    private String expectedAudience = "组织成员";
    private String organizingUnit;
    private String onsiteId;
    private String conflictReason;
    private String sourceEvidence;

    public void setScenario(ActivityDtos.Scenario scenario, String department, String onsite) {
        activityType = scenario.activityType();
        openScope = scenario.openScope();
        riskLevel = scenario.riskLevel();
        expectedAudience = scenario.expectedAudience().trim();
        organizingUnit = department;
        onsiteId = onsite;
        conflictReason = null;
        sourceEvidence = null;
    }

    public ActivityDtos.Scenario scenario() {
        return new ActivityDtos.Scenario(activityType, openScope, riskLevel, expectedAudience, getOnsiteId());
    }

    public String getOnsiteId() { return onsiteId == null ? ownerId : onsiteId; }
    public String getOrganizingUnit() { return organizingUnit; }
    public String getConflictReason() { return conflictReason; }
    public void setConflictReason(String message) { conflictReason = message; }
    public String getSourceEvidence() { return sourceEvidence; }
    public void setSourceEvidence(String evidence) { sourceEvidence = evidence; }

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, length = 1000)
    private String purpose;

    @Column(nullable = false)
    private int participantCount;

    @Column(nullable = false)
    private LocalDateTime startsAt;

    @Column(nullable = false)
    private LocalDateTime endsAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApplicationStatus status;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private long entityVersion;

    @OneToMany(mappedBy = "application", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ResourceDemandEntity> demands = new ArrayList<>();

    protected ActivityApplicationEntity() {
    }

    public ActivityApplicationEntity(
            String ownerId,
            String title,
            String purpose,
            int participantCount,
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {
        this.id = UUID.randomUUID();
        this.ownerId = ownerId;
        this.onsiteId = ownerId;
        this.title = title;
        this.purpose = purpose;
        this.participantCount = participantCount;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.status = ApplicationStatus.DRAFT;
    }

    @PrePersist
    void prePersist() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }

    public void addDemand(ResourceDemandEntity demand) {
        demand.attachTo(this);
        demands.add(demand);
    }

    public void updateDraft(
            String title,
            String purpose,
            int participantCount,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            List<ResourceDemandEntity> replacementDemands
    ) {
        this.title = title;
        this.purpose = purpose;
        this.participantCount = participantCount;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        demands.clear();
        replacementDemands.forEach(this::addDemand);
    }

    public void applyConfirmedChange(
            String title,
            String purpose,
            int participantCount,
            LocalDateTime startsAt,
            LocalDateTime endsAt,
            List<ResourceDemandEntity> replacementDemands
    ) {
        this.title = title;
        this.purpose = purpose;
        this.participantCount = participantCount;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        demands.clear();
        replacementDemands.forEach(this::addDemand);
    }

    public UUID getId() {
        return id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public String getTitle() {
        return title;
    }

    public String getPurpose() {
        return purpose;
    }

    public int getParticipantCount() {
        return participantCount;
    }

    public LocalDateTime getStartsAt() {
        return startsAt;
    }

    public LocalDateTime getEndsAt() {
        return endsAt;
    }

    public ApplicationStatus getStatus() {
        return status;
    }

    public void setStatus(ApplicationStatus status) {
        this.status = status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getEntityVersion() {
        return entityVersion;
    }

    public List<ResourceDemandEntity> getDemands() {
        return demands;
    }
}
