package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.opportunities.OpportunityModerationHistory;
import com.kasumio.admin.internal.opportunities.OpportunityModerationHistoryRepository;
import com.kasumio.admin.internal.outbox.OutboxService;
import com.kasumio.admin.internal.rbac.AdminAuthEvaluator;
import com.kasumio.opportunity.Opportunity;
import com.kasumio.opportunity.OpportunityAdminPort;
import com.kasumio.opportunity.OpportunityStatus;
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
@RequestMapping("/api/admin/opportunities")
@PreAuthorize("hasRole('ADMIN')")
public class AdminOpportunityController {

    private static final Set<String> VALID_MOD_STATES = Set.of(
            "DRAFT", "SUBMITTED", "UNDER_REVIEW", "APPROVED", "REJECTED", "NEEDS_CHANGES", "PUBLISHED", "ARCHIVED"
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "title", "createdAt", "moderationStatus", "status");

    private final OpportunityAdminPort opportunityAdminPort;
    private final OpportunityModerationHistoryRepository historyRepository;
    private final AdminAuthEvaluator authEvaluator;
    private final AdminAuditService auditService;
    private final OutboxService outboxService;

    public AdminOpportunityController(OpportunityAdminPort opportunityAdminPort,
                                      OpportunityModerationHistoryRepository historyRepository,
                                      AdminAuthEvaluator authEvaluator,
                                      AdminAuditService auditService,
                                      OutboxService outboxService) {
        this.opportunityAdminPort = opportunityAdminPort;
        this.historyRepository = historyRepository;
        this.authEvaluator = authEvaluator;
        this.auditService = auditService;
        this.outboxService = outboxService;
    }

    @GetMapping
    @PreAuthorize("@adminAuth.hasPermission('opportunities.moderate')")
    public ResponseEntity<Page<Map<String, Object>>> listOpportunities(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String moderationStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "DESC") String sortDir) {

        String safeSort = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "createdAt";
        Sort.Direction dir = "ASC".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50), Sort.by(dir, safeSort));

        return ResponseEntity.ok(opportunityAdminPort.searchOpportunities(query, moderationStatus, pageable)
                .map(this::toDto));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@adminAuth.hasPermission('opportunities.moderate')")
    public ResponseEntity<Map<String, Object>> getDetail(@PathVariable Long id) {
        Opportunity opp = opportunityAdminPort.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Opportunity not found"));
        Map<String, Object> detail = new LinkedHashMap<>(toDto(opp));
        detail.put("description", opp.getDescription());
        detail.put("history", historyRepository.findByOpportunityIdOrderByCreatedAtDesc(id).stream().map(h -> Map.of(
                "id", h.getId(),
                "fromStatus", h.getFromStatus(),
                "toStatus", h.getToStatus(),
                "moderatorEmail", h.getModeratorEmail() != null ? h.getModeratorEmail() : "",
                "reason", h.getReason(),
                "createdAt", h.getCreatedAt()
        )).toList());
        return ResponseEntity.ok(detail);
    }

    @PostMapping("/{id}/moderate")
    @PreAuthorize("@adminAuth.hasPermission('opportunities.moderate')")
    @Transactional
    public ResponseEntity<Map<String, Object>> moderateOpportunity(
            @PathVariable Long id,
            @Valid @RequestBody ModerateRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        String target = req.targetStatus().trim().toUpperCase();
        if (!VALID_MOD_STATES.contains(target)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid moderation status: " + target);
        }

        Opportunity opp = opportunityAdminPort.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Opportunity not found"));
        if (req.expectedVersion() != null && !req.expectedVersion().equals(opp.getVersion())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Opportunity was modified concurrently. Please refresh.");
        }

        String prevMod = opp.getModerationStatus();
        opp.setModerationStatus(target);
        opp.setModeratedBy(actor.userId());
        opp.setModerationReason(req.reason().trim());
        opp.setModeratedAt(Instant.now());

        if ("PUBLISHED".equals(target) || "APPROVED".equals(target)) {
            opp.setStatus(OpportunityStatus.PUBLISHED);
        } else if ("ARCHIVED".equals(target) || "REJECTED".equals(target)) {
            opp.setStatus(OpportunityStatus.CLOSED);
        }

        opp = opportunityAdminPort.save(opp);

        historyRepository.save(new OpportunityModerationHistory(
                id, prevMod, target, actor.userId(), actor.email(), req.reason().trim()
        ));

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "OPPORTUNITY_MODERATED_" + target, "OPPORTUNITY", String.valueOf(id), req.reason().trim(),
                Map.of("moderationStatus", prevMod), Map.of("moderationStatus", target), "SUCCESS", null);

        outboxService.enqueue("OPPORTUNITY_MODERATION_NOTIFICATION",
                "opp-mod:" + id + ":" + target + ":" + opp.getVersion(),
                Map.of("opportunityId", id, "title", opp.getTitle(), "status", target));

        return ResponseEntity.ok(toDto(opp));
    }

    private Map<String, Object> toDto(Opportunity o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.getId());
        m.put("title", o.getTitle());
        m.put("type", o.getType().name());
        m.put("workType", o.getWorkType().name());
        m.put("location", o.getLocation());
        m.put("status", o.getStatus().name());
        m.put("moderationStatus", o.getModerationStatus());
        m.put("moderationReason", o.getModerationReason());
        m.put("moderatedAt", o.getModeratedAt());
        m.put("migratedApproved", o.isMigratedApproved());
        m.put("version", o.getVersion());
        m.put("createdAt", o.getCreatedAt());
        return m;
    }

    public record ModerateRequest(
            @NotBlank String targetStatus,
            @NotBlank @Size(min = 10, max = 1000) String reason,
            Long expectedVersion
    ) {}
}
