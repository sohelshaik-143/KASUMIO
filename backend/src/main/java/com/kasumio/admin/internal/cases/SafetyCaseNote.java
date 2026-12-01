package com.kasumio.admin.internal.cases;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "safety_case_notes")
public class SafetyCaseNote {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "case_id", nullable = false)
    private Long caseId;

    @Column(name = "author_id", nullable = false)
    private Long authorId;

    @Column(name = "author_email", nullable = false)
    private String authorEmail;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String note;

    @Column(name = "is_internal", nullable = false)
    private boolean internal = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public SafetyCaseNote() {}
    public SafetyCaseNote(Long caseId, Long authorId, String authorEmail, String note, boolean internal) {
        this.caseId = caseId;
        this.authorId = authorId;
        this.authorEmail = authorEmail;
        this.note = note;
        this.internal = internal;
    }

    public Long getId() { return id; }
    public Long getCaseId() { return caseId; }
    public Long getAuthorId() { return authorId; }
    public String getAuthorEmail() { return authorEmail; }
    public String getNote() { return note; }
    public boolean isInternal() { return internal; }
    public Instant getCreatedAt() { return createdAt; }
}
