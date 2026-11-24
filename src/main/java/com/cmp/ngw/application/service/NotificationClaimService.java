package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Handles the claim phase of the three-phase delivery architecture.
 *
 * Phase 1: Atomic claim that transitions PENDING -> PROCESSING with
 * durable fencing token. This transaction commits before any external
 * provider interaction, so PROCESSING state survives JVM crashes.
 */
@Service
public class NotificationClaimService {

    private static final Logger log = LoggerFactory.getLogger(NotificationClaimService.class);

    private final NotificationRepository notificationRepository;

    public NotificationClaimService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    /**
     * Claims a notification for processing.
     *
     * Atomically transitions PENDING -> PROCESSING, stamps the staleness
     * timestamp and a fresh fencing token. Returns the token if the claim
     * succeeded; empty if another worker already claimed it.
     *
     * @param notificationId the notification to claim
     * @return fencing token if claimed, empty otherwise
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<Claim> claim(UUID notificationId) {
        Instant now = Instant.now();
        UUID token = UUID.randomUUID();

        int claimed = notificationRepository.claimForProcessing(notificationId, now, token);
        if (claimed == 0) {
            log.debug("Notification {} already claimed by another worker; skipping.", notificationId);
            return Optional.empty();
        }

        log.info("Notification {} claimed for processing (token={})", notificationId, token);
        return Optional.of(new Claim(notificationId, token));
    }

    /**
     * Claims a stale PROCESSING notification for recovery.
     *
     * Refreshes the staleness timestamp and generates a new fencing token.
     * Returns the new token if the claim succeeded; empty if another worker
     * already recovered it or it was reclaimed by normal delivery.
     *
     * @param notificationId the notification to reclaim
     * @param cutoff threshold for staleness
     * @return new fencing token if reclaimed, empty otherwise
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<Claim> claimForRecovery(UUID notificationId, Instant cutoff) {
        Instant now = Instant.now();
        UUID token = UUID.randomUUID();

        int claimed = notificationRepository.claimForRecovery(notificationId, cutoff, now, token);
        if (claimed == 0) {
            log.debug("Notification {} already recovered or finished; skipping.", notificationId);
            return Optional.empty();
        }

        log.info("Notification {} reclaimed for recovery (token={})", notificationId, token);
        return Optional.of(new Claim(notificationId, token));
    }

    /** Encapsulates the result of a successful claim. */
    public record Claim(UUID notificationId, UUID token) {}
}
