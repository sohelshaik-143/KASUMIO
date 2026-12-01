package com.kasumio.admin.internal.users;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AdminUserNoteRepository extends JpaRepository<AdminUserNote, Long> {
    List<AdminUserNote> findByUserIdOrderByCreatedAtDesc(Long userId);
}
