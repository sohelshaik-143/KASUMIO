package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.orgs.OrganizationVerificationHistory;
import com.kasumio.admin.internal.orgs.OrganizationVerificationHistoryRepository;
import com.kasumio.admin.internal.outbox.OutboxService;
import com.kasumio.admin.internal.rbac.AdminAuthEvaluator;
import com.kasumio.organization.Organization;
import com.kasumio.organization.OrganizationAdminPort;
import com.kasumio.organization.OrganizationApprovalStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/admin/organizations")
@PreAuthorize("hasRole('ADMIN')")
public class AdminOrganizationController {

    private static final Set<String> VALID_STATES = Set.of(
            "SUBMITTED", "UNDER_REVIEW", "VERIFIED", "REJECTED", "MORE_INFO_REQUIRED"
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "name", "verificationStatus", "type");

    private final OrganizationAdminPort organizationAdminPort;
    private final OrganizationVerificationHistoryRepository historyRepository;
    private final AdminAuthEvaluator authEvaluator;
    private final AdminAuditService auditService;
    private final OutboxService outboxService;

    public AdminOrganizationController(OrganizationAdminPort organizationAdminPort,
                                       OrganizationVerificationHistoryRepository historyRepository,
                                       AdminAuthEvaluator authEvaluator,
                                       AdminAuditService auditService,
                                       OutboxService outboxService) {
        this.organizationAdminPort = organizationAdminPort;
        this.historyRepository = historyRepository;
        this.authEvaluator = authEvaluator;
        this.auditService = auditService;
        this.outboxService = outboxService;
    }

    @GetMapping
    @PreAuthorize("@adminAuth.hasPermission('recruiters.verify') or @adminAuth.hasPermission('users.read')")
    public ResponseEntity<Page<Map<String, Object>>> listOrganizations(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String verificationStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "id") String sortBy,
            @RequestParam(defaultValue = "DESC") String sortDir) {

        String safeSort = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "id";
        Sort.Direction dir = "ASC".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50), Sort.by(dir, safeSort));

        return ResponseEntity.ok(organizationAdminPort.searchOrganizations(query, verificationStatus, pageable)
                .map(this::toOrgDto));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@adminAuth.hasPermission('recruiters.verify') or @adminAuth.hasPermission('users.read')")
    public ResponseEntity<Map<String, Object>> getOrganizationDetail(@PathVariable Long id) {
        Organization org = organizationAdminPort.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
        Map<String, Object> detail = new LinkedHashMap<>(toOrgDto(org));
        detail.put("history", historyRepository.findByOrganizationIdOrderByCreatedAtDesc(id).stream().map(h -> Map.of(
                "id", h.getId(),
                "fromStatus", h.getFromStatus(),
                "toStatus", h.getToStatus(),
                "reviewerEmail", h.getReviewerEmail() != null ? h.getReviewerEmail() : "",
                "reason", h.getReason(),
                "createdAt", h.getCreatedAt()
        )).toList());
        return ResponseEntity.ok(detail);
    }

    @PostMapping("/{id}/transition")
    @PreAuthorize("@adminAuth.hasPermission('recruiters.verify')")
    @Transactional
    public ResponseEntity<Map<String, Object>> transitionVerification(
            @PathVariable Long id,
            @Valid @RequestBody OrgTransitionRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        String targetState = req.targetStatus().trim().toUpperCase();
        if (!VALID_STATES.contains(targetState)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid verification status: " + targetState);
        }

        Organization org = organizationAdminPort.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
        if (req.expectedVersion() != null && !req.expectedVersion().equals(org.getVersion())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization was updated concurrently. Please refresh.");
        }

        String prevState = org.getVerificationStatus();
        org.setVerificationStatus(targetState);
        org.setReviewedBy(actor.userId());
        org.setReviewReason(req.reason().trim());
        org.setReviewedAt(Instant.now());

        if ("VERIFIED".equals(targetState)) {
            org.setApprovalStatus(OrganizationApprovalStatus.APPROVED);
        } else if ("REJECTED".equals(targetState)) {
            org.setApprovalStatus(OrganizationApprovalStatus.REJECTED);
        } else {
            org.setApprovalStatus(OrganizationApprovalStatus.PENDING);
        }
        org.setVerificationStatus(targetState);
        org = organizationAdminPort.save(org);

        int activatedRecruiters = 0;
        if ("VERIFIED".equals(targetState)) {
            activatedRecruiters = organizationAdminPort.activateRecruitersForOrganization(id);
        }

        historyRepository.save(new OrganizationVerificationHistory(
                id, prevState, targetState, actor.userId(), actor.email(), req.reason().trim()
        ));

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "ORG_VERIFICATION_" + targetState, "ORGANIZATION", String.valueOf(id), req.reason().trim(),
                Map.of("verificationStatus", prevState),
                Map.of("verificationStatus", targetState, "activatedRecruiters", activatedRecruiters),
                "SUCCESS", null);

        outboxService.enqueue("ORG_VERIFICATION_NOTIFICATION",
                "org-verify:" + id + ":" + targetState + ":" + org.getVersion(),
                Map.of("organizationId", id, "organizationName", org.getName(), "status", targetState));

        return ResponseEntity.ok(toOrgDto(org));
    }

    private Map<String, Object> toOrgDto(Organization org) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", org.getId());
        m.put("name", org.getName());
        m.put("type", org.getType().name());
        m.put("website", org.getWebsite());
        m.put("approvalStatus", org.getApprovalStatus().name());
        m.put("verificationStatus", org.getVerificationStatus());
        m.put("reviewReason", org.getReviewReason());
        m.put("reviewedAt", org.getReviewedAt());
        m.put("version", org.getVersion());
        return m;
    }

    public record OrgTransitionRequest(
            @NotBlank String targetStatus,
            @NotBlank @Size(min = 10, max = 1000) String reason,
            Long expectedVersion
    ) {}
}
