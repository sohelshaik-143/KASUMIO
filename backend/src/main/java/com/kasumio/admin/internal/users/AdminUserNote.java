package com.kasumio.admin.internal.users;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "admin_user_notes")
public class AdminUserNote {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "author_id", nullable = false)
    private Long authorId;

    @Column(name = "author_email", nullable = false)
    private String authorEmail;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public AdminUserNote() {}
    public AdminUserNote(Long userId, Long authorId, String authorEmail, String note) {
        this.userId = userId;
        this.authorId = authorId;
        this.authorEmail = authorEmail;
        this.note = note;
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public Long getAuthorId() { return authorId; }
    public String getAuthorEmail() { return authorEmail; }
    public String getNote() { return note; }
    public Instant getCreatedAt() { return createdAt; }
}
