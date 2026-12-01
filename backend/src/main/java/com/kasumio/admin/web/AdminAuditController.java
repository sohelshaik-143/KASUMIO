package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditLog;
import com.kasumio.admin.audit.AdminAuditService;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
@RequestMapping("/api/admin/audit")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAuditController {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "createdAt", "action", "actorEmail", "targetType", "outcome");

    private final AdminAuditService auditService;

    public AdminAuditController(AdminAuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping
    @PreAuthorize("@adminAuth.hasPermission('audit.read')")
    public ResponseEntity<Page<AdminAuditLog>> searchAuditLogs(
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String outcome,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "DESC") String sortDir) {

        String safeSort = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "createdAt";
        Sort.Direction dir = "ASC".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50), Sort.by(dir, safeSort));

        return ResponseEntity.ok(auditService.search(buildSpec(actor, action, targetType, outcome), pageable));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@adminAuth.hasPermission('audit.read')")
    public ResponseEntity<AdminAuditLog> getDetail(@PathVariable Long id) {
        return ResponseEntity.ok(auditService.getById(id));
    }

    @GetMapping("/export")
    @PreAuthorize("@adminAuth.hasPermission('audit.export')")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) String outcome) {

        Page<AdminAuditLog> logs = auditService.search(
                buildSpec(actor, action, targetType, outcome),
                PageRequest.of(0, 1000, Sort.by(Sort.Direction.DESC, "createdAt"))
        );

        StringBuilder sb = new StringBuilder();
        sb.append("id,createdAt,actorEmail,actorRole,action,targetType,targetId,outcome,correlationId,reason\n");
        for (AdminAuditLog log : logs.getContent()) {
            sb.append(log.getId()).append(',')
              .append(csvEscape(String.valueOf(log.getCreatedAt()))).append(',')
              .append(csvEscape(log.getActorEmail())).append(',')
              .append(csvEscape(log.getActorRole())).append(',')
              .append(csvEscape(log.getAction())).append(',')
              .append(csvEscape(log.getTargetType())).append(',')
              .append(csvEscape(log.getTargetId())).append(',')
              .append(csvEscape(log.getOutcome())).append(',')
              .append(csvEscape(log.getCorrelationId())).append(',')
              .append(csvEscape(log.getReason())).append('\n');
        }

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv; charset=utf-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"kasumio-admin-audit.csv\"")
                .body(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private Specification<AdminAuditLog> buildSpec(String actor, String action, String targetType, String outcome) {
        return (root, cq, cb) -> {
            var preds = new ArrayList<jakarta.persistence.criteria.Predicate>();
            if (actor != null && !actor.isBlank()) {
                preds.add(cb.like(cb.lower(root.get("actorEmail")), "%" + actor.trim().toLowerCase() + "%"));
            }
            if (action != null && !action.isBlank()) {
                preds.add(cb.like(cb.lower(root.get("action")), "%" + action.trim().toLowerCase() + "%"));
            }
            if (targetType != null && !targetType.isBlank()) {
                preds.add(cb.equal(root.get("targetType"), targetType.trim().toUpperCase()));
            }
            if (outcome != null && !outcome.isBlank()) {
                preds.add(cb.equal(root.get("outcome"), outcome.trim().toUpperCase()));
            }
            return cb.and(preds.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    }

    private String csvEscape(String value) {
        if (value == null) return "";
        String safe = value;
        if (!safe.isEmpty() && ("=+-@".indexOf(safe.charAt(0)) >= 0)) {
            safe = "'" + safe;
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
