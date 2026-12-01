package com.kasumio.admin.web;

import com.kasumio.admin.internal.outbox.OutboxService;
import com.kasumio.assessment.judge.CodeJudge;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/health")
@PreAuthorize("hasRole('ADMIN')")
public class AdminHealthController {

    private final DataSource dataSource;
    private final OutboxService outboxService;
    private final CodeJudge codeJudge;

    public AdminHealthController(DataSource dataSource, OutboxService outboxService, CodeJudge codeJudge) {
        this.dataSource = dataSource;
        this.outboxService = outboxService;
        this.codeJudge = codeJudge;
    }

    @GetMapping
    @PreAuthorize("@adminAuth.hasPermission('health.read')")
    public ResponseEntity<Map<String, Object>> getHealth() {
        return ResponseEntity.ok(computeHealthSnapshot());
    }

    public Map<String, Object> computeHealthSnapshot() {
        Map<String, Object> db = checkDatabase();
        Map<String, Object> disk = checkDisk();
        OutboxService.QueueDepth queue = outboxService.getQueueDepth();

        String judgeStatus;
        String judgeName = "unknown";
        String judgeReason;
        try {
            judgeName = codeJudge.getJudgeName();
            if (codeJudge.isAvailable()) {
                judgeStatus = "HEALTHY";
                judgeReason = "Connected to " + judgeName;
            } else if ("DisabledCodeJudge".equalsIgnoreCase(judgeName)) {
                judgeStatus = "DISABLED";
                judgeReason = "Intentionally disabled by configuration (kasumio.assessment.judge.type=disabled). Configure an external isolated judge to enable.";
            } else {
                judgeStatus = "UNAVAILABLE";
                judgeReason = judgeName + " is unreachable or failed its health check.";
            }
        } catch (Exception e) {
            judgeStatus = "UNKNOWN";
            judgeReason = "Unable to query CodeJudge status.";
        }

        String outboxStatus = queue.deadLetter() > 0 ? "DEGRADED" : "HEALTHY";
        String overall = "UNAVAILABLE".equals(db.get("status")) ? "UNAVAILABLE"
                : ("DEGRADED".equals(outboxStatus) || "DEGRADED".equals(disk.get("status")) ? "DEGRADED" : "HEALTHY");

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("overall", overall);
        res.put("checkedAt", Instant.now());
        res.put("database", db);
        res.put("disk", disk);
        res.put("outbox", Map.of(
                "status", outboxStatus,
                "pending", queue.pending(),
                "retrying", queue.retrying(),
                "deadLetter", queue.deadLetter(),
                "completed", queue.completed()
        ));
        res.put("codeJudge", Map.of(
                "status", judgeStatus,
                "judgeName", judgeName,
                "reason", judgeReason
        ));
        return res;
    }

    private Map<String, Object> checkDatabase() {
        long start = System.currentTimeMillis();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT 1")) {
            ps.execute();
            long latencyMs = System.currentTimeMillis() - start;
            return Map.of("status", "HEALTHY", "latencyMs", latencyMs);
        } catch (Exception e) {
            return Map.of("status", "UNAVAILABLE", "error", "Database probe failed");
        }
    }

    private Map<String, Object> checkDisk() {
        try {
            File root = new File(".");
            long freeBytes = root.getUsableSpace();
            long totalBytes = root.getTotalSpace();
            long freeMb = freeBytes / (1024 * 1024);
            String status = freeMb < 100 ? "DEGRADED" : "HEALTHY";
            return Map.of("status", status, "freeMb", freeMb, "totalMb", totalBytes / (1024 * 1024));
        } catch (Exception e) {
            return Map.of("status", "UNKNOWN");
        }
    }
}
