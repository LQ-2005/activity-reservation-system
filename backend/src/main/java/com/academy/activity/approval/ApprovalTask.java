package com.academy.activity.approval;

import java.time.Instant;
import java.util.UUID;

import com.academy.activity.activity.ActivityApplication;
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
        name = "approval_task",
        indexes = {
                @Index(name = "idx_approval_application", columnList = "applicationId"),
                @Index(name = "idx_approval_role_status", columnList = "assigneeRole,status")
        }
)
public class ApprovalTask {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID applicationId;

    @Column(nullable = false)
    private String approvalType;

    @Column(nullable = false)
    private String assigneeRole;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApprovalStatus status;

    private String comment;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant decidedAt;

    protected ApprovalTask() {
    }

    public ApprovalTask(
            ActivityApplication application,
            String approvalType,
            String assigneeRole
    ) {
        this.applicationId = application.getId();
        this.approvalType = approvalType;
        this.assigneeRole = assigneeRole;
        this.status = ApprovalStatus.PENDING;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

    public void decide(ApprovalStatus decision, String decisionComment) {
        this.status = decision;
        this.comment = decisionComment;
        this.decidedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getApplicationId() {
        return applicationId;
    }

    public String getApprovalType() {
        return approvalType;
    }

    public String getAssigneeRole() {
        return assigneeRole;
    }

    public ApprovalStatus getStatus() {
        return status;
    }

    public String getComment() {
        return comment;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}

