package com.kasumio.admin.web;

import com.kasumio.admin.audit.AdminAuditLog;
import com.kasumio.admin.audit.AdminAuditService;
import com.kasumio.admin.internal.cases.SafetyCaseRepository;
import com.kasumio.admin.internal.outbox.OutboxService;
import com.kasumio.opportunity.OpportunityAdminPort;
import com.kasumio.opportunity.OpportunityStatus;
import com.kasumio.organization.OrganizationAdminPort;
import com.kasumio.user.Role;
import com.kasumio.user.UserAdminPort;
import com.kasumio.user.UserStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/overview")
@PreAuthorize("hasRole('ADMIN')")
public class AdminOverviewController {

    private final UserAdminPort userAdminPort;
    private final OrganizationAdminPort organizationAdminPort;
    private final OpportunityAdminPort opportunityAdminPort;
    private final SafetyCaseRepository safetyCaseRepository;
    private final OutboxService outboxService;
    private final AdminAuditService auditService;
    private final AdminHealthController healthController;

    public AdminOverviewController(UserAdminPort userAdminPort,
                                   OrganizationAdminPort organizationAdminPort,
                                   OpportunityAdminPort opportunityAdminPort,
                                   SafetyCaseRepository safetyCaseRepository,
                                   OutboxService outboxService,
                                   AdminAuditService auditService,
                                   AdminHealthController healthController) {
        this.userAdminPort = userAdminPort;
        this.organizationAdminPort = organizationAdminPort;
        this.opportunityAdminPort = opportunityAdminPort;
        this.safetyCaseRepository = safetyCaseRepository;
        this.outboxService = outboxService;
        this.auditService = auditService;
        this.healthController = healthController;
    }

    @GetMapping
    @PreAuthorize("@adminAuth.hasPermission('users.read') or @adminAuth.hasPermission('health.read') or @adminAuth.hasPermission('audit.read')")
    public ResponseEntity<Map<String, Object>> getOverview() {
        long totalStudents = userAdminPort.countByRole(Role.STUDENT);
        long totalRecruiters = userAdminPort.countByRole(Role.RECRUITER);
        long pendingRecruiters = userAdminPort.countByRoleAndStatus(Role.RECRUITER, UserStatus.PENDING);
        long pendingOrgs = organizationAdminPort.countByVerificationStatus("SUBMITTED")
                + organizationAdminPort.countByVerificationStatus("UNDER_REVIEW");
        long activeOpportunities = opportunityAdminPort.countByStatus(OpportunityStatus.PUBLISHED);
        long pendingOpportunities = opportunityAdminPort.countByModerationStatus("SUBMITTED")
                + opportunityAdminPort.countByModerationStatus("UNDER_REVIEW");
        long openCases = safetyCaseRepository.countByStatusIn(List.of("NEW", "TRIAGED", "INVESTIGATING", "ACTION_REQUIRED"));
        OutboxService.QueueDepth queue = outboxService.getQueueDepth();

        List<Map<String, Object>> recentAudit = auditService.search(null,
                        PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "createdAt")))
                .getContent().stream().map(this::mapAuditSummary).toList();

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("students", totalStudents);
        counts.put("recruiters", totalRecruiters);
        counts.put("pendingRecruiters", pendingRecruiters);
        counts.put("pendingOrganizations", pendingOrgs);
        counts.put("activeOpportunities", activeOpportunities);
        counts.put("pendingOpportunities", pendingOpportunities);
        counts.put("openCases", openCases);
        counts.put("failedJobs", queue.deadLetter());
        counts.put("pendingJobs", queue.pending() + queue.retrying());

        return ResponseEntity.ok(Map.of(
                "counts", counts,
                "recentAudit", recentAudit,
                "health", healthController.computeHealthSnapshot()
        ));
    }

    private Map<String, Object> mapAuditSummary(AdminAuditLog log) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", log.getId());
        m.put("actorEmail", log.getActorEmail());
        m.put("actorRole", log.getActorRole());
        m.put("action", log.getAction());
        m.put("targetType", log.getTargetType());
        m.put("targetId", log.getTargetId());
        m.put("outcome", log.getOutcome());
        m.put("createdAt", log.getCreatedAt());
        return m;
    }
}
