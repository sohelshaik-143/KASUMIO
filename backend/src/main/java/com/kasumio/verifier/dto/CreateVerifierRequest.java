package com.kasumio.verifier.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class CreateVerifierRequest {

    @NotBlank @Email
    private String email;

    @NotBlank @Size(min = 10, max = 128)
    private String password;

    @NotBlank
    private String fullName;

    @NotBlank
    private String domainSpecializations;

    private String qualificationSummary;
    private String coiOrganizations;

    @Min(1)
    private int maxConcurrentCases = 10;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getDomainSpecializations() { return domainSpecializations; }
    public void setDomainSpecializations(String domainSpecializations) { this.domainSpecializations = domainSpecializations; }
    public String getQualificationSummary() { return qualificationSummary; }
    public void setQualificationSummary(String qualificationSummary) { this.qualificationSummary = qualificationSummary; }
    public String getCoiOrganizations() { return coiOrganizations; }
    public void setCoiOrganizations(String coiOrganizations) { this.coiOrganizations = coiOrganizations; }
    public int getMaxConcurrentCases() { return maxConcurrentCases; }
    public void setMaxConcurrentCases(int maxConcurrentCases) { this.maxConcurrentCases = maxConcurrentCases; }
}
