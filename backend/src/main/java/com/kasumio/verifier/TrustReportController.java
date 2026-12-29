package com.kasumio.verifier;

import com.kasumio.verifier.dto.DisputeRequest;
import com.kasumio.verifier.dto.EvidenceTrustReportDto;
import com.kasumio.verifier.dto.VerifierCaseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/evidence")
@Tag(name = "Trust Report & Disputes", description = "Evidence Trust Records, independent review requests, and disputes")
public class TrustReportController {

    private final EvidenceTrustReportService trustReportService;
    private final VerifierCaseService caseService;
    private final DisputeService disputeService;

    public TrustReportController(EvidenceTrustReportService trustReportService,
                                 VerifierCaseService caseService,
                                 DisputeService disputeService) {
        this.trustReportService = trustReportService;
        this.caseService = caseService;
        this.disputeService = disputeService;
    }

    @GetMapping("/{id}/trust-report")
    @PreAuthorize("hasAnyRole('STUDENT', 'RECRUITER', 'VERIFIER', 'ADMIN')")
    @Operation(summary = "Get generated Layer 6 Evidence Trust Report for an evidence item")
    public ResponseEntity<EvidenceTrustReportDto> getTrustReport(@PathVariable Long id) {
        return ResponseEntity.ok(trustReportService.getTrustReport(id));
    }

    @PostMapping("/{id}/request-review")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Request independent human verification for an evidence item")
    public ResponseEntity<VerifierCaseDto> requestReview(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body) {
        String reason = body != null ? body.get("reason") : null;
        return new ResponseEntity<>(caseService.requestIndependentReview(id, reason), HttpStatus.CREATED);
    }

    @PostMapping("/{id}/disputes")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Dispute a verification decision and route to an independent second verifier")
    public ResponseEntity<EvidenceTrustReportDto.DisputeSummary> openDispute(
            @PathVariable Long id,
            @Valid @RequestBody DisputeRequest request) {
        return new ResponseEntity<>(disputeService.openDispute(id, request), HttpStatus.CREATED);
    }
}
