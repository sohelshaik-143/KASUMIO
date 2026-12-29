package com.kasumio.verifier.dto;

import com.kasumio.verifier.VerifierDecisionType;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class VerifierDecisionRequest {

    @NotNull(message = "Decision is required")
    private VerifierDecisionType decision;

    @NotBlank(message = "Evaluated scope is required")
    @Size(min = 5, max = 2000, message = "Evaluated scope must be between 5 and 2000 characters")
    private String scope;

    @NotBlank(message = "Explicit limitations are required")
    @Size(min = 5, max = 2000, message = "Explicit limitations must be between 5 and 2000 characters")
    private String limitations;

    @NotBlank(message = "Evidence-backed rationale is required")
    @Size(min = 15, max = 4000, message = "Please provide a clear evidence-backed rationale (at least 15 characters) explaining why this is verified or not")
    private String rationale;

    @AssertTrue(message = "Conflict-of-interest attestation is mandatory before submitting a decision")
    private boolean coiAttested;

    public VerifierDecisionType getDecision() { return decision; }
    public void setDecision(VerifierDecisionType decision) { this.decision = decision; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getLimitations() { return limitations; }
    public void setLimitations(String limitations) { this.limitations = limitations; }
    public String getRationale() { return rationale; }
    public void setRationale(String rationale) { this.rationale = rationale; }
    public boolean isCoiAttested() { return coiAttested; }
    public void setCoiAttested(boolean coiAttested) { this.coiAttested = coiAttested; }
}
