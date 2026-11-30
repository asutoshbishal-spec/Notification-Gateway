package com.cmp.ngw.application.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that the atomic PENDING -> PROCESSING claim update allows exactly
 * one winner when two workers race for the same notification.
 *
 * The outcome is deterministic: the claim is a single conditional UPDATE, so
 * even if the two threads serialize, the second claim observes status !=
 * PENDING and returns empty. No timing assumptions are required.
 */
@SpringBootTest
class NotificationClaimConcurrencyIntegrationTest {

    private static final UUID TEMPLATE_ID =
            UUID.fromString("11111111-1111-1111-1111-111111111101");

    private static final int ITERATIONS = 10;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NotificationClaimService claimService;

    @Test
    void concurrentClaimsProduceExactlyOneWinner() throws Exception {
        List<UUID> insertedIds = new ArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < ITERATIONS; i++) {
                UUID notificationId = insertNotification();
                insertedIds.add(notificationId);

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);

                Callable<Optional<NotificationClaimService.Claim>> task = () -> {
                    ready.countDown();
                    assertTrue(start.await(30, TimeUnit.SECONDS));
                    return claimService.claim(notificationId);
                };

                Future<Optional<NotificationClaimService.Claim>> first =
                        executor.submit(task);
                Future<Optional<NotificationClaimService.Claim>> second =
                        executor.submit(task);

                // Release both workers simultaneously.
                assertTrue(ready.await(30, TimeUnit.SECONDS));
                start.countDown();

                Optional<NotificationClaimService.Claim> claimA =
                        first.get(60, TimeUnit.SECONDS);
                Optional<NotificationClaimService.Claim> claimB =
                        second.get(60, TimeUnit.SECONDS);

                int successes = (claimA.isPresent() ? 1 : 0)
                        + (claimB.isPresent() ? 1 : 0);
                assertEquals(1, successes,
                        "iteration " + i + ": expected exactly one winning claim");

                // The persisted row must carry the winner's token as the
                // single active processing token.
                ClaimState state = readClaimState(notificationId);
                assertEquals("PROCESSING", state.status());
                assertNotNull(state.processingToken());

                UUID winnerToken = claimA.isPresent()
                        ? claimA.get().token() : claimB.get().token();
                assertEquals(winnerToken.toString(), state.processingToken(),
                        "iteration " + i + ": persisted token must match the winning claim");
            }
        } finally {
            try {
                executor.shutdownNow();
                try {
                    assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS),
                            "executor did not terminate before cleanup");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            } finally {
                for (UUID id : insertedIds) {
                    jdbcTemplate.update(
                            "DELETE FROM notifications WHERE notification_id = ?", id);
                }
            }
        }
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
                "concurrency-test-client",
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
                SELECT status, processing_token
                FROM notifications
                WHERE notification_id = ?
                """,
                (rs, rowNum) -> new ClaimState(
                        rs.getString("status"),
                        rs.getString("processing_token")
                ),
                notificationId
        );
    }

    private record ClaimState(
            String status,
            String processingToken
    ) {}
}
