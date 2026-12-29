package com.kasumio.evidence.dto;

import com.kasumio.evidence.EvidenceSourceType;
import com.kasumio.evidence.EvidenceType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.URL;

import java.util.List;

public class EvidenceRequest {

    private Long skillId;

    private List<Long> skillIds;

    @NotBlank(message = "Title is required")
    @Size(max = 255, message = "Title cannot exceed 255 characters")
    private String title;

    private String description;

    @NotBlank(message = "Evidence URL is required")
    @URL(message = "Must be a valid URL")
    @jakarta.validation.constraints.Pattern(regexp = "^https?://.*", message = "Evidence URL must start with http:// or https://")
    @Size(max = 1024, message = "URL cannot exceed 1024 characters")
    private String evidenceUrl;

    @NotNull(message = "Evidence type is required")
    private EvidenceType evidenceType;

    private EvidenceSourceType sourceType;

    @Size(max = 64, message = "Commit SHA cannot exceed 64 characters")
    private String commitSha;

    @Size(max = 2000, message = "Contribution declaration cannot exceed 2000 characters")
    private String contributionDeclaration;

    @Size(max = 255, message = "Screenshot key cannot exceed 255 characters")
    @Pattern(regexp = "^$|^[a-zA-Z0-9._-]+$", message = "Invalid screenshot key format")
    private String screenshotKey;

    public EvidenceRequest() {}

    public EvidenceRequest(Long skillId, String title, String description, String evidenceUrl, EvidenceType evidenceType) {
        this.skillId = skillId;
        this.title = title;
        this.description = description;
        this.evidenceUrl = evidenceUrl;
        this.evidenceType = evidenceType;
    }

    public Long getSkillId() {
        return skillId;
    }

    public void setSkillId(Long skillId) {
        this.skillId = skillId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getEvidenceUrl() {
        return evidenceUrl;
    }

    public void setEvidenceUrl(String evidenceUrl) {
        this.evidenceUrl = evidenceUrl;
    }

    public EvidenceType getEvidenceType() {
        return evidenceType;
    }

    public void setEvidenceType(EvidenceType evidenceType) {
        this.evidenceType = evidenceType;
    }

    public EvidenceSourceType getSourceType() { return sourceType; }
    public void setSourceType(EvidenceSourceType sourceType) { this.sourceType = sourceType; }
    public String getCommitSha() { return commitSha; }
    public void setCommitSha(String commitSha) { this.commitSha = commitSha; }
    public String getContributionDeclaration() { return contributionDeclaration; }
    public void setContributionDeclaration(String contributionDeclaration) { this.contributionDeclaration = contributionDeclaration; }
    public List<Long> getSkillIds() { return skillIds; }
    public void setSkillIds(List<Long> skillIds) { this.skillIds = skillIds; }
    public String getScreenshotKey() { return screenshotKey; }
    public void setScreenshotKey(String screenshotKey) { this.screenshotKey = screenshotKey; }
}
