package com.kasumio.admin.internal.outbox;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface OutboxJobRepository extends JpaRepository<OutboxJob, Long> {
    Optional<OutboxJob> findByIdempotencyKey(String idempotencyKey);
    List<OutboxJob> findByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(List<String> statuses, Instant now, Pageable pageable);
    long countByStatus(String status);
}
