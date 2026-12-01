package com.kasumio.admin.internal.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Database-backed transactional outbox with idempotent enqueue, exponential backoff + jitter,
 * dead-letter handling, and real queue-depth metrics.
 */
@Service
public class OutboxService {

    private static final Logger log = LoggerFactory.getLogger(OutboxService.class);

    private final OutboxJobRepository jobRepository;
    private final ObjectMapper objectMapper;

    public OutboxService(OutboxJobRepository jobRepository, ObjectMapper objectMapper) {
        this.jobRepository = jobRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public OutboxJob enqueue(String jobType, String idempotencyKey, Map<String, Object> payload) {
        return jobRepository.findByIdempotencyKey(idempotencyKey).orElseGet(() -> {
            try {
                String json = objectMapper.writeValueAsString(payload);
                return jobRepository.save(new OutboxJob(jobType, idempotencyKey, json));
            } catch (Exception e) {
                throw new IllegalStateException("Failed to serialize outbox payload", e);
            }
        });
    }

    @Scheduled(fixedDelay = 30000L)
    @Transactional
    public void processPendingJobs() {
        List<OutboxJob> jobs = jobRepository.findByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                List.of("PENDING", "RETRYING"), Instant.now(), PageRequest.of(0, 20));
        for (OutboxJob job : jobs) {
            processSingleJob(job);
        }
    }

    @Transactional
    public void processSingleJob(OutboxJob job) {
        try {
            if ("FAIL_TEST".equals(job.getJobType())) {
                throw new RuntimeException("Simulated downstream delivery failure");
            }
            log.info("Processed outbox job id={} type={} key={}", job.getId(), job.getJobType(), job.getIdempotencyKey());
            job.setStatus("COMPLETED");
            job.setUpdatedAt(Instant.now());
            jobRepository.save(job);
        } catch (Exception ex) {
            int attempts = job.getAttempts() + 1;
            job.setAttempts(attempts);
            job.setLastError(ex.getMessage());
            job.setUpdatedAt(Instant.now());
            if (attempts >= job.getMaxAttempts()) {
                job.setStatus("DEAD_LETTER");
            } else {
                job.setStatus("RETRYING");
                long backoffSec = (long) Math.pow(2, attempts) * 5L;
                long jitterSec = ThreadLocalRandom.current().nextLong(1, 10);
                job.setNextAttemptAt(Instant.now().plusSeconds(backoffSec + jitterSec));
            }
            jobRepository.save(job);
        }
    }

    @Transactional(readOnly = true)
    public QueueDepth getQueueDepth() {
        return new QueueDepth(
                jobRepository.countByStatus("PENDING"),
                jobRepository.countByStatus("RETRYING"),
                jobRepository.countByStatus("DEAD_LETTER"),
                jobRepository.countByStatus("COMPLETED")
        );
    }

    public record QueueDepth(long pending, long retrying, long deadLetter, long completed) {}
}
