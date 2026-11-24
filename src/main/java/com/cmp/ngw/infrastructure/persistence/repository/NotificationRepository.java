package com.cmp.ngw.infrastructure.persistence.repository;

import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<NotificationEntity, UUID> {

    Optional<NotificationEntity> findByNotificationId(UUID notificationId);

    Optional<NotificationEntity> findByClientIdAndIdempotencyKey(String clientId, String idempotencyKey);

    List<NotificationEntity> findByReferenceId(String referenceId, Pageable pageable);

    /**
     * Notifications eligible for a delivery attempt:
     * PENDING and due (next_attempt_at null or in the past).
     */
    @Query("""
            SELECT n FROM NotificationEntity n
            WHERE n.status = com.cmp.ngw.domain.enums.NotificationStatus.PENDING
              AND (n.nextAttemptAt IS NULL OR n.nextAttemptAt <= :now)
            ORDER BY n.requestTimestamp ASC
            """)
    List<NotificationEntity> findDuePending(@Param("now") Instant now, Pageable pageable);

    /**
     * Safe claiming: atomically transitions PENDING -> PROCESSING with
     * staleness timestamp and fencing token. Returns 1 when this worker
     * instance won the claim, 0 when another instance already took it.
     */
    @Modifying
    @Query("""
            UPDATE NotificationEntity n
            SET n.status = com.cmp.ngw.domain.enums.NotificationStatus.PROCESSING,
                n.processingStartedAt = :now,
                n.processingToken = :token
            WHERE n.notificationId = :id
              AND n.status = com.cmp.ngw.domain.enums.NotificationStatus.PENDING
            """)
    int claimForProcessing(@Param("id") UUID id,
                           @Param("now") Instant now,
                           @Param("token") UUID token);

    /**
     * Reclaims a stale PROCESSING notification for recovery.
     * Refreshes staleness timestamp and generates a new fencing token.
     * Atomic — only one recovery worker wins.
     */
    @Modifying
    @Query("""
            UPDATE NotificationEntity n
            SET n.processingStartedAt = :now,
                n.processingToken = :token
            WHERE n.notificationId = :id
              AND n.status = com.cmp.ngw.domain.enums.NotificationStatus.PROCESSING
              AND (n.processingStartedAt IS NULL
                   OR n.processingStartedAt < :cutoff)
            """)
    int claimForRecovery(@Param("id") UUID id,
                         @Param("cutoff") Instant cutoff,
                         @Param("now") Instant now,
                         @Param("token") UUID token);

    /**
     * Stale PROCESSING candidates: older than cutoff or with NULL timestamp
     * (legacy rows from before the claim columns were added).
     */
    @Query("""
            SELECT n FROM NotificationEntity n
            WHERE n.status = com.cmp.ngw.domain.enums.NotificationStatus.PROCESSING
              AND (n.processingStartedAt IS NULL
                   OR n.processingStartedAt < :cutoff)
            ORDER BY n.processingStartedAt ASC NULLS FIRST
            """)
    List<NotificationEntity> findStaleProcessing(@Param("cutoff") Instant cutoff, Pageable pageable);

    /**
     * Pessimistic write lock for fenced completion.
     * Ensures the row cannot be modified between fence verification and update.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT n FROM NotificationEntity n WHERE n.notificationId = :id")
    Optional<NotificationEntity> findByNotificationIdForUpdate(@Param("id") UUID id);

    @Query("""
            SELECT n FROM NotificationEntity n
            WHERE n.status = :status
            """)
    List<NotificationEntity> findByStatus(@Param("status") NotificationStatus status, Pageable pageable);
}
