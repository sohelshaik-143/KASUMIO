package com.kasumio.organization;

import jakarta.persistence.*;

@Entity
@Table(name = "organizations")
public class Organization {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private OrganizationType type;

    @Column(name = "website")
    private String website;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 50)
    private OrganizationApprovalStatus approvalStatus = OrganizationApprovalStatus.APPROVED;

    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @Column(name = "verification_status", nullable = false, length = 50)
    private String verificationStatus = "SUBMITTED";

    @Column(name = "reviewed_by")
    private Long reviewedBy;

    @Column(name = "review_reason", columnDefinition = "TEXT")
    private String reviewReason;

    @Column(name = "reviewed_at")
    private java.time.Instant reviewedAt;

    public Organization() {}

    public Organization(Long id, String name, OrganizationType type, String website) {
        this.id = id;
        this.name = name;
        this.type = type;
        this.website = website;
        this.approvalStatus = OrganizationApprovalStatus.APPROVED;
    }

    public Organization(String name, OrganizationType type, String website) {
        this.name = name;
        this.type = type;
        this.website = website;
        this.approvalStatus = OrganizationApprovalStatus.APPROVED;
    }

    public Organization(String name, OrganizationType type, String website, OrganizationApprovalStatus approvalStatus) {
        this.name = name;
        this.type = type;
        this.website = website;
        this.approvalStatus = approvalStatus != null ? approvalStatus : OrganizationApprovalStatus.APPROVED;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public OrganizationType getType() {
        return type;
    }

    public void setType(OrganizationType type) {
        this.type = type;
    }

    public String getWebsite() {
        return website;
    }

    public void setWebsite(String website) {
        this.website = website;
    }

    public OrganizationApprovalStatus getApprovalStatus() {
        return approvalStatus;
    }

    public void setApprovalStatus(OrganizationApprovalStatus approvalStatus) {
        this.approvalStatus = approvalStatus;
        if (approvalStatus == OrganizationApprovalStatus.APPROVED) {
            this.verificationStatus = "VERIFIED";
        } else if (approvalStatus == OrganizationApprovalStatus.REJECTED) {
            this.verificationStatus = "REJECTED";
        } else {
            this.verificationStatus = "SUBMITTED";
        }
    }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
    public String getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(String verificationStatus) { this.verificationStatus = verificationStatus; }
    public Long getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(Long reviewedBy) { this.reviewedBy = reviewedBy; }
    public String getReviewReason() { return reviewReason; }
    public void setReviewReason(String reviewReason) { this.reviewReason = reviewReason; }
    public java.time.Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(java.time.Instant reviewedAt) { this.reviewedAt = reviewedAt; }

    public boolean isApproved() {
        return this.approvalStatus == OrganizationApprovalStatus.APPROVED;
    }
}
