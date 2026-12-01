package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.cases.*;
import com.kasumio.admin.internal.outbox.OutboxService;
import com.kasumio.admin.internal.rbac.AdminAuthEvaluator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/admin/cases")
@PreAuthorize("hasRole('ADMIN')")
public class AdminCaseController {

    private static final Set<String> VALID_STATUSES = Set.of(
            "NEW", "TRIAGED", "INVESTIGATING", "ACTION_REQUIRED", "RESOLVED", "DISMISSED"
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "createdAt", "updatedAt", "severity", "priority", "status");
    private static final long MAX_ATTACHMENT_BYTES = 5 * 1024 * 1024; // 5 MB
    private static final Path ATTACHMENT_DIR = Paths.get("uploads", "case-attachments").toAbsolutePath().normalize();

    private final SafetyCaseRepository caseRepository;
    private final SafetyCaseNoteRepository noteRepository;
    private final SafetyCaseAttachmentRepository attachmentRepository;
    private final AdminAuthEvaluator authEvaluator;
    private final AdminAuditService auditService;
    private final OutboxService outboxService;

    public AdminCaseController(SafetyCaseRepository caseRepository,
                               SafetyCaseNoteRepository noteRepository,
                               SafetyCaseAttachmentRepository attachmentRepository,
                               AdminAuthEvaluator authEvaluator,
                               AdminAuditService auditService,
                               OutboxService outboxService) {
        this.caseRepository = caseRepository;
        this.noteRepository = noteRepository;
        this.attachmentRepository = attachmentRepository;
        this.authEvaluator = authEvaluator;
        this.auditService = auditService;
        this.outboxService = outboxService;
    }

    @GetMapping
    @PreAuthorize("@adminAuth.hasPermission('cases.manage')")
    public ResponseEntity<Page<Map<String, Object>>> listCases(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "DESC") String sortDir) {

        String safeSort = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "createdAt";
        Sort.Direction dir = "ASC".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 50), Sort.by(dir, safeSort));

        Specification<SafetyCase> spec = (root, cq, cb) -> {
            var preds = new ArrayList<jakarta.persistence.criteria.Predicate>();
            if (status != null && !status.isBlank()) preds.add(cb.equal(root.get("status"), status.trim().toUpperCase()));
            if (severity != null && !severity.isBlank()) preds.add(cb.equal(root.get("severity"), severity.trim().toUpperCase()));
            return cb.and(preds.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        return ResponseEntity.ok(caseRepository.findAll(spec, pageable).map(this::toDto));
    }

    @PostMapping
    @PreAuthorize("@adminAuth.hasPermission('cases.manage')")
    @Transactional
    public ResponseEntity<Map<String, Object>> createCase(@Valid @RequestBody CreateCaseRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();

        SafetyCase sc = new SafetyCase();
        sc.setCaseNumber("CASE-" + Long.toString(System.currentTimeMillis(), 36).toUpperCase());
        sc.setTitle(req.title().trim());
        sc.setDescription(req.description().trim());
        sc.setCategory(req.category().trim().toUpperCase());
        sc.setSeverity(req.severity() != null ? req.severity().trim().toUpperCase() : "MEDIUM");
        sc.setPriority(req.priority() != null ? req.priority().trim().toUpperCase() : "NORMAL");
        sc.setTargetType(req.targetType());
        sc.setTargetId(req.targetId());
        sc.setReportedBy(actor.userId());
        sc.setStatus("NEW");
        sc = caseRepository.save(sc);

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "SAFETY_CASE_CREATED", "SAFETY_CASE", String.valueOf(sc.getId()),
                "Created safety case: " + sc.getCaseNumber(), null, Map.of("caseNumber", sc.getCaseNumber()), "SUCCESS", null);

        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(sc));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@adminAuth.hasPermission('cases.manage')")
    public ResponseEntity<Map<String, Object>> getCaseDetail(@PathVariable Long id) {
        SafetyCase sc = caseRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found"));
        Map<String, Object> detail = new LinkedHashMap<>(toDto(sc));
        detail.put("description", sc.getDescription());
        detail.put("notes", noteRepository.findByCaseIdOrderByCreatedAtDesc(id).stream().map(n -> Map.of(
                "id", n.getId(), "authorEmail", n.getAuthorEmail(), "note", n.getNote(),
                "internal", n.isInternal(), "createdAt", n.getCreatedAt()
        )).toList());
        detail.put("attachments", attachmentRepository.findByCaseIdOrderByCreatedAtDesc(id).stream().map(a -> Map.of(
                "id", a.getId(), "originalFilename", a.getOriginalFilename(),
                "contentType", a.getContentType(), "sizeBytes", a.getSizeBytes(), "createdAt", a.getCreatedAt()
        )).toList());
        return ResponseEntity.ok(detail);
    }

    @PostMapping("/{id}/transition")
    @PreAuthorize("@adminAuth.hasPermission('cases.manage')")
    @Transactional
    public ResponseEntity<Map<String, Object>> transitionCase(@PathVariable Long id, @Valid @RequestBody CaseTransitionRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        String target = req.targetStatus().trim().toUpperCase();
        if (!VALID_STATUSES.contains(target)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid case status: " + target);
        }

        SafetyCase sc = caseRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found"));
        if (req.expectedVersion() != null && !req.expectedVersion().equals(sc.getVersion())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Case was updated concurrently");
        }

        String prev = sc.getStatus();
        sc.setStatus(target);
        if (req.assignedTo() != null) sc.setAssignedTo(req.assignedTo());
        if ("RESOLVED".equals(target) || "DISMISSED".equals(target)) {
            sc.setResolutionSummary(req.reason().trim());
        }
        sc.setUpdatedAt(Instant.now());
        sc = caseRepository.save(sc);

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "SAFETY_CASE_" + target, "SAFETY_CASE", String.valueOf(id), req.reason().trim(),
                Map.of("status", prev), Map.of("status", target), "SUCCESS", null);

        outboxService.enqueue("SAFETY_CASE_UPDATED",
                "case:" + id + ":" + target + ":" + sc.getVersion(),
                Map.of("caseId", id, "caseNumber", sc.getCaseNumber(), "status", target));

        return ResponseEntity.ok(toDto(sc));
    }

    @PostMapping("/{id}/notes")
    @PreAuthorize("@adminAuth.hasPermission('cases.manage')")
    @Transactional
    public ResponseEntity<Map<String, Object>> addNote(@PathVariable Long id, @Valid @RequestBody CaseNoteRequest req) {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        caseRepository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found"));
        SafetyCaseNote saved = noteRepository.save(new SafetyCaseNote(id, actor.userId(), actor.email(), req.note().trim(), true));
        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "SAFETY_CASE_NOTE_ADDED", "SAFETY_CASE", String.valueOf(id), "Added investigation note",
                null, Map.of("noteId", saved.getId()), "SUCCESS", null);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "id", saved.getId(), "authorEmail", saved.getAuthorEmail(), "note", saved.getNote(), "createdAt", saved.getCreatedAt()
        ));
    }

    @PostMapping("/{id}/attachments")
    @PreAuthorize("@adminAuth.hasPermission('cases.manage')")
    @Transactional
    public ResponseEntity<Map<String, Object>> uploadAttachment(@PathVariable Long id, @RequestParam("file") MultipartFile file) throws IOException {
        AdminAuthEvaluator.AdminActor actor = authEvaluator.requireCurrentActor();
        caseRepository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found"));

        if (file.isEmpty() || file.getSize() > MAX_ATTACHMENT_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Attachment must be between 1 byte and 5 MB");
        }
        byte[] bytes = file.getBytes();
        String detectedMime = detectAllowedMagicMime(bytes);
        if (detectedMime == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported or unsafe file type. Allowed: PNG, JPEG, PDF, TXT (SVG prohibited).");
        }

        Files.createDirectories(ATTACHMENT_DIR);
        String storageKey = UUID.randomUUID().toString();
        Files.write(ATTACHMENT_DIR.resolve(storageKey), bytes);

        String originalName = file.getOriginalFilename() != null ? file.getOriginalFilename().replaceAll("[^A-Za-z0-9._-]", "_") : "evidence";
        SafetyCaseAttachment att = attachmentRepository.save(new SafetyCaseAttachment(id, actor.userId(), originalName, storageKey, detectedMime, bytes.length));

        auditService.record(actor.userId(), actor.email(), actor.roleName(),
                "SAFETY_CASE_ATTACHMENT_UPLOADED", "SAFETY_CASE", String.valueOf(id), "Uploaded case evidence attachment",
                null, Map.of("attachmentId", att.getId(), "contentType", detectedMime, "sizeBytes", bytes.length), "SUCCESS", null);

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "id", att.getId(), "originalFilename", att.getOriginalFilename(),
                "contentType", att.getContentType(), "sizeBytes", att.getSizeBytes(), "createdAt", att.getCreatedAt()
        ));
    }

    @GetMapping("/{id}/attachments/{attId}")
    @PreAuthorize("@adminAuth.hasPermission('cases.manage')")
    public ResponseEntity<Resource> downloadAttachment(@PathVariable Long id, @PathVariable Long attId) throws IOException {
        SafetyCaseAttachment att = attachmentRepository.findById(attId)
                .filter(a -> a.getCaseId().equals(id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Attachment not found"));
        Path filePath = ATTACHMENT_DIR.resolve(att.getStorageKey()).normalize();
        if (!filePath.startsWith(ATTACHMENT_DIR) || !Files.exists(filePath)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Attachment file missing");
        }
        Resource resource = new UrlResource(filePath.toUri());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(att.getContentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + att.getOriginalFilename() + "\"")
                .body(resource);
    }

    private String detectAllowedMagicMime(byte[] bytes) {
        if (bytes.length >= 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47) {
            return "image/png";
        }
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (bytes.length >= 4 && bytes[0] == 0x25 && bytes[1] == 0x50 && bytes[2] == 0x44 && bytes[3] == 0x46) {
            return "application/pdf";
        }
        // Reject SVG/HTML scripts
        String head = new String(bytes, 0, Math.min(bytes.length, 256)).toLowerCase(Locale.ROOT);
        if (head.contains("<svg") || head.contains("<html") || head.contains("<script")) {
            return null;
        }
        boolean printableText = true;
        for (int i = 0; i < Math.min(bytes.length, 512); i++) {
            int b = bytes[i] & 0xFF;
            if (b == 0) { printableText = false; break; }
        }
        return printableText ? "text/plain" : null;
    }

    private Map<String, Object> toDto(SafetyCase sc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", sc.getId());
        m.put("caseNumber", sc.getCaseNumber());
        m.put("title", sc.getTitle());
        m.put("category", sc.getCategory());
        m.put("severity", sc.getSeverity());
        m.put("priority", sc.getPriority());
        m.put("status", sc.getStatus());
        m.put("targetType", sc.getTargetType());
        m.put("targetId", sc.getTargetId());
        m.put("assignedTo", sc.getAssignedTo());
        m.put("resolutionSummary", sc.getResolutionSummary());
        m.put("version", sc.getVersion());
        m.put("createdAt", sc.getCreatedAt());
        m.put("updatedAt", sc.getUpdatedAt());
        return m;
    }

    public record CreateCaseRequest(
            @NotBlank @Size(min = 5, max = 255) String title,
            @NotBlank @Size(min = 10, max = 4000) String description,
            @NotBlank String category,
            String severity,
            String priority,
            String targetType,
            String targetId
    ) {}

    public record CaseTransitionRequest(
            @NotBlank String targetStatus,
            @NotBlank @Size(min = 10, max = 1000) String reason,
            Long assignedTo,
            Long expectedVersion
    ) {}

    public record CaseNoteRequest(@NotBlank @Size(min = 3, max = 2000) String note) {}
}
