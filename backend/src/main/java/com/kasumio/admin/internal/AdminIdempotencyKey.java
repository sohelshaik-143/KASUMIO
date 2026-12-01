package com.kasumio.admin.internal;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "admin_idempotency_keys")
public class AdminIdempotencyKey {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @Column(nullable = false, length = 100)
    private String action;

    @Column(name = "response_json", columnDefinition = "TEXT")
    private String responseJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public AdminIdempotencyKey() {}
    public AdminIdempotencyKey(String idempotencyKey, Long actorId, String action, String responseJson) {
        this.idempotencyKey = idempotencyKey;
        this.actorId = actorId;
        this.action = action;
        this.responseJson = responseJson;
    }

    public Long getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getResponseJson() { return responseJson; }
}
