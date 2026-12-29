package com.kasumio.evidence;

import com.kasumio.evidence.dto.EvidenceRequest;
import com.kasumio.evidence.dto.EvidenceResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/evidence")
@Tag(name = "Evidence", description = "Student evidence submission, tracking, and retrieval")
public class EvidenceController {

    private final EvidenceService evidenceService;

    public EvidenceController(EvidenceService evidenceService) {
        this.evidenceService = evidenceService;
    }

    @GetMapping
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "List all evidence submitted by authenticated student")
    public ResponseEntity<List<EvidenceResponse>> getMyEvidence() {
        return ResponseEntity.ok(evidenceService.getMyEvidence());
    }

    @PostMapping
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Create and submit new evidence linked to a skill")
    public ResponseEntity<EvidenceResponse> createEvidence(@Valid @RequestBody EvidenceRequest request) {
        return new ResponseEntity<>(evidenceService.createEvidence(request), HttpStatus.CREATED);
    }

    @GetMapping("/{id}")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('STUDENT', 'RECRUITER', 'ADMIN')")
    @Operation(summary = "Get evidence details by ID (Owner, authorized recruiter, or admin)")
    public ResponseEntity<EvidenceResponse> getEvidenceById(@PathVariable Long id) {
        return ResponseEntity.ok(evidenceService.getEvidenceById(id));
    }

    @PutMapping("/{id}")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Update evidence by ID (Student owner only)")
    public ResponseEntity<EvidenceResponse> updateEvidence(@PathVariable Long id, @Valid @RequestBody EvidenceRequest request) {
        return ResponseEntity.ok(evidenceService.updateEvidence(id, request));
    }

    @DeleteMapping("/{id}")
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Delete evidence by ID (Student owner only)")
    public ResponseEntity<Void> deleteEvidence(@PathVariable Long id) {
        evidenceService.deleteEvidence(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/pending-verification")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('RECRUITER', 'ADMIN')")
    @Operation(summary = "List unverified evidence for verifiers (Recruiters / Admins)")
    public ResponseEntity<List<EvidenceResponse>> getPendingVerificationEvidence() {
        return ResponseEntity.ok(evidenceService.getPendingVerificationEvidence());
    }

    @PostMapping(value = "/screenshot", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "Upload a validated evidence screenshot (JPG, PNG, WebP up to 5MB)")
    public ResponseEntity<Map<String, String>> uploadScreenshot(@RequestParam("file") MultipartFile file) {
        return ResponseEntity.ok(evidenceService.uploadScreenshot(file));
    }

    @GetMapping("/screenshots/{key}")
    @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('STUDENT', 'RECRUITER', 'VERIFIER', 'ADMIN')")
    @Operation(summary = "Retrieve an evidence screenshot (authorized viewers only)")
    public ResponseEntity<byte[]> getScreenshot(@PathVariable String key) {
        var resource = evidenceService.loadAuthorizedScreenshot(key);
        return ResponseEntity.ok()
                .contentType(resource.mediaType())
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
                .body(resource.bytes());
    }
}
