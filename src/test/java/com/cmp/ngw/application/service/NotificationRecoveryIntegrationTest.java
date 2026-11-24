
package com.cmp.ngw.application.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class NotificationRecoveryIntegrationTest {

    private static final UUID TEMPLATE_ID =
            UUID.fromString("11111111-1111-1111-1111-111111111101");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NotificationClaimService claimService;

    @Test
    void claimCommitsProcessingStateAndTokenVisibleToIndependentRead() {

        // Arrange: insert a PENDING notification.
        UUID notificationId = insertNotification();

        assertEquals(
                "PENDING",
                readClaimState(notificationId).status()
        );

        // Act: execute the real Spring-managed claim service.
        var claim = claimService.claim(notificationId);

        // Assert: claim succeeded.
        assertTrue(claim.isPresent());
        assertEquals(notificationId, claim.get().notificationId());

        // Read directly from the database after the claim transaction returns.
        ClaimState state = readClaimState(notificationId);

        assertEquals("PROCESSING", state.status());
        assertNotNull(state.processingStartedAt());
        assertNotNull(state.processingToken());

        assertEquals(
                claim.get().token().toString(),
                state.processingToken()
        );

        // A second claim must not acquire the same notification.
        assertTrue(claimService.claim(notificationId).isEmpty());

        // Confirm that the original committed claim remains unchanged.
        ClaimState finalState = readClaimState(notificationId);

        assertEquals("PROCESSING", finalState.status());
        assertEquals(state.processingToken(), finalState.processingToken());
    }

    @Test
    void recoveryClaimCommitsNewTokenVisibleToIndependentRead() {

        // Arrange: insert a notification and mark it as stale PROCESSING.
        UUID notificationId = insertNotification();

        Instant staleTime = Instant.now().minusSeconds(600);

        jdbcTemplate.update("""
                UPDATE notifications
                SET status = 'PROCESSING',
                    processing_started_at = ?
                WHERE notification_id = ?
                """,
                Timestamp.from(staleTime),
                notificationId
        );

        // Act: reclaim the stale notification in a new transaction.
        Instant cutoff = Instant.now().minusSeconds(300);

        var claim = claimService.claimForRecovery(notificationId, cutoff);

        // Assert: recovery claim succeeded.
        assertTrue(claim.isPresent());
        assertEquals(notificationId, claim.get().notificationId());

        // Verify committed values through an independent JDBC read.
        ClaimState state = readClaimState(notificationId);

        assertEquals("PROCESSING", state.status());
        assertNotNull(state.processingStartedAt());
        assertNotNull(state.processingToken());

        assertEquals(
                claim.get().token().toString(),
                state.processingToken()
        );

        assertTrue(state.processingStartedAt().toInstant().isAfter(staleTime));

        // A second recovery claim must not reclaim the freshly claimed row.
        assertTrue(
                claimService.claimForRecovery(notificationId, cutoff).isEmpty()
        );
    }

    private UUID insertNotification() {

        UUID notificationId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO notifications (
                    notification_id,
                    notification_type,
                    template_id,
                    client_id,
                    idempotency_key,
                    template_data,
                    status,
                    attempt_count,
                    request_timestamp
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                notificationId,
                "PARTNER_ONBOARDING",
                TEMPLATE_ID,
                "transaction-test-client",
                UUID.randomUUID().toString(),
                "{}",
                "PENDING",
                0,
                Timestamp.from(Instant.now())
        );

        return notificationId;
    }

    private ClaimState readClaimState(UUID notificationId) {

        return jdbcTemplate.queryForObject("""
                SELECT status, processing_started_at, processing_token
                FROM notifications
                WHERE notification_id = ?
                """,
                (rs, rowNum) -> new ClaimState(
                        rs.getString("status"),
                        rs.getTimestamp("processing_started_at"),
                        rs.getString("processing_token")
                ),
                notificationId
        );
    }

    private record ClaimState(
            String status,
            Timestamp processingStartedAt,
            String processingToken
    ) {}
}
