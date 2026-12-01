package com.kasumio.admin.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kasumio.common.CorrelationIdFilter;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Transactional append-only audit service with automatic sensitive-field masking.
 */
@Service
public class AdminAuditService {

    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password", "passwordhash", "secret", "totpsecret", "token", "apikey", "privatekey", "recoverycode"
    );

    private final AdminAuditLogRepository repository;
    private final ObjectMapper objectMapper;

    public AdminAuditService(AdminAuditLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AdminAuditLog record(Long actorId, String actorEmail, String actorRole,
                                String action, String targetType, String targetId,
                                String reason, Object previousState, Object newState,
                                String outcome, Map<String, Object> metadata) {
        String prevJson = serializeMasked(previousState);
        String newJson = serializeMasked(newState);
        String metaJson = serializeMasked(metadata);
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);

        AdminAuditLog entry = new AdminAuditLog(
                actorId,
                actorEmail != null ? actorEmail : "system",
                actorRole != null ? actorRole : "SYSTEM",
                action,
                targetType,
                String.valueOf(targetId),
                reason != null ? reason : "Administrative action",
                prevJson,
                newJson,
                correlationId,
                outcome != null ? outcome : "SUCCESS",
                metaJson
        );
        return repository.save(entry);
    }

    @Transactional(readOnly = true)
    public Page<AdminAuditLog> search(Specification<AdminAuditLog> spec, Pageable pageable) {
        return repository.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public AdminAuditLog getById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Audit log not found: " + id));
    }

    private String serializeMasked(Object obj) {
        if (obj == null) return null;
        try {
            if (obj instanceof Map<?, ?> map) {
                Map<Object, Object> masked = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    String k = String.valueOf(e.getKey()).toLowerCase();
                    boolean sensitive = SENSITIVE_KEYS.stream().anyMatch(k::contains);
                    masked.put(e.getKey(), sensitive ? "***MASKED***" : e.getValue());
                }
                return objectMapper.writeValueAsString(masked);
            }
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{\"serializationError\":true}";
        }
    }
}
