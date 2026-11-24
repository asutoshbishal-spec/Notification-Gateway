package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.enums.AttemptStatus;
import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.infrastructure.configuration.NgwProperties;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationAttemptEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationAttemptRepository;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Handles the completion phase of the three-phase delivery architecture.
 *
 * Phase 3: Fenced completion that atomically updates notification status
 * and records attempt history. Acquires a pessimistic write lock and verifies
 * the fencing token before making changes. This prevents concurrent completions
 * from clobbering each other (e.g., a live worker vs recovery).
 */
@Service
public class NotificationCompletionService {

    private static final Logger log = LoggerFactory.getLogger(NotificationCompletionService.class);

    private final NotificationRepository notificationRepository;
    private final NotificationAttemptRepository attemptRepository;
    private final NgwProperties properties;

    public NotificationCompletionService(NotificationRepository notificationRepository,
                                        NotificationAttemptRepository attemptRepository,
                                        NgwProperties properties) {
        this.notificationRepository = notificationRepository;
        this.attemptRepository = attemptRepository;
        this.properties = properties;
    }

    /**
     * Completes a processing notification with the given outcome.
     *
     * Acquires a pessimistic write lock, verifies the fencing token, increments
     * attempt count exactly once, records the attempt, and applies the status
     * transition. Returns true if the completion succeeded; false if the fence
     * was lost (row already reclaimed or completed elsewhere).
     *
     * @param notificationId the notification to complete
     * @param token the fencing token from the claim phase
     * @param kind the classification of the outcome
     * @param errorCode optional error code for failures
     * @param errorMessage optional error message for failures
     * @return true if completed, false if fence lost
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean complete(UUID notificationId, UUID token, CompletionKind kind,
                            String errorCode, String errorMessage) {
        NotificationEntity n = notificationRepository.findByNotificationIdForUpdate(notificationId)
                .orElse(null);
        if (n == null) {
            log.warn("Notification {} not found during completion; skipping.", notificationId);
            return false;
        }

        // Fence verification: row must still be PROCESSING with matching token
        if (n.getStatus() != NotificationStatus.PROCESSING || !token.equals(n.getProcessingToken())) {
            log.debug("Fence lost for notification {} (status={}, token expected={})",
                    notificationId, n.getStatus(), token);
            return false;
        }

        int attemptNumber = n.getAttemptCount() + 1;
        n.setAttemptCount(attemptNumber);
        n.setProcessingStartedAt(null);
        n.setProcessingToken(null);

        int maxAttempts = properties.getWorker().getMaxAttempts();
        boolean exhausted = attemptNumber >= maxAttempts;

        Instant now = Instant.now();

        switch (kind) {
            case SUCCESS -> {
                n.setStatus(NotificationStatus.SENT);
                n.setSentTimestamp(now);
                n.setNextAttemptAt(null);
                n.setFailureReason(null);
                recordAttempt(n, attemptNumber, AttemptStatus.SUCCESS, null, null);
                log.info("Notification {} completed successfully (attempt={})", notificationId, attemptNumber);
            }
            case PERMANENT -> {
                n.setStatus(NotificationStatus.FAILED);
                n.setNextAttemptAt(null);
                n.setFailureReason(sanitize(errorMessage));
                recordAttempt(n, attemptNumber, AttemptStatus.PERMANENT_FAILURE, errorCode, errorMessage);
                log.error("Notification {} permanently failed (attempt={}, code={})",
                        notificationId, attemptNumber, errorCode);
            }
            case RETRYABLE -> {
                if (exhausted) {
                    n.setStatus(NotificationStatus.FAILED);
                    n.setNextAttemptAt(null);
                    n.setFailureReason(sanitize(errorMessage));
                    recordAttempt(n, attemptNumber, AttemptStatus.PERMANENT_FAILURE,
                            "DELIVERY_FAILED", errorMessage);
                    log.error("Notification {} failed after {} attempts. Reason: {}",
                            notificationId, attemptNumber, sanitize(errorMessage));
                } else {
                    // Exponential backoff: base * 2^(attempt-1), capped
                    long backoff = Math.min(
                            properties.getWorker().getBackoffBaseMs() * (1L << Math.min(attemptNumber - 1, 20)),
                            properties.getWorker().getBackoffMaxMs());
                    n.setStatus(NotificationStatus.PENDING);
                    n.setNextAttemptAt(now.plusMillis(backoff));
                    n.setFailureReason(sanitize(errorMessage));
                    recordAttempt(n, attemptNumber, AttemptStatus.RETRYABLE_FAILURE,
                            "SMTP_TRANSIENT", errorMessage);
                    log.warn("Notification {} attempt {} failed; retry at {} (backoff {} ms). Reason: {}",
                            notificationId, attemptNumber, n.getNextAttemptAt(), backoff, sanitize(errorMessage));
                }
            }
            case RECOVERED -> {
                if (exhausted) {
                    n.setStatus(NotificationStatus.FAILED);
                    n.setNextAttemptAt(null);
                    n.setFailureReason(sanitize(errorMessage));
                    recordAttempt(n, attemptNumber, AttemptStatus.PERMANENT_FAILURE,
                            errorCode, errorMessage);
                    log.error("Notification {} failed after {} attempts during recovery",
                            notificationId, attemptNumber);
                } else {
                    n.setStatus(NotificationStatus.PENDING);
                    n.setNextAttemptAt(now);
                    n.setFailureReason(sanitize(errorMessage));
                    recordAttempt(n, attemptNumber, AttemptStatus.RETRYABLE_FAILURE,
                            errorCode, errorMessage);
                    log.info("Notification {} recovered from stale PROCESSING; requeued for immediate retry",
                            notificationId);
                }
            }
        }

        notificationRepository.save(n);
        return true;
    }

    private void recordAttempt(NotificationEntity notification, int attemptNumber,
                               AttemptStatus status, String errorCode, String errorMessage) {
        NotificationAttemptEntity attempt = new NotificationAttemptEntity();
        attempt.setNotification(notification);
        attempt.setAttemptNumber(attemptNumber);
        attempt.setAttemptStatus(status);
        attempt.setErrorCode(errorCode);
        attempt.setErrorMessage(errorMessage == null ? null : sanitize(errorMessage));
        attemptRepository.save(attempt);
    }

    /** Removes credential-looking content and bounds length before persistence. */
    private String sanitize(String message) {
        if (message == null) {
            return null;
        }
        String cleaned = message
                .replaceAll("(?i)(password|passwd|secret|token|api[-_]?key)\\s*[=:]\\s*\\S+", "$1=***")
                .replaceAll("(?i)bearer\\s+\\S+", "Bearer ***");
        return cleaned.length() > 900 ? cleaned.substring(0, 900) : cleaned;
    }
}
