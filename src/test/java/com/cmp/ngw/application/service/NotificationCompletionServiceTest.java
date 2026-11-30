package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.enums.AttemptStatus;
import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.infrastructure.configuration.NgwProperties;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationAttemptEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationAttemptRepository;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationCompletionServiceTest {

    @Mock private NotificationRepository notificationRepository;
    @Mock private NotificationAttemptRepository attemptRepository;
    private NgwProperties properties;

    private NotificationCompletionService completionService;

    @BeforeEach
    void setUp() {
        properties = new NgwProperties();
        properties.getWorker().setMaxAttempts(3);
        properties.getWorker().setBackoffBaseMs(1000);
        properties.getWorker().setBackoffMaxMs(60000);
        completionService = new NotificationCompletionService(notificationRepository, attemptRepository, properties);
    }

    private NotificationEntity processingNotification(UUID id, UUID token) {
        NotificationEntity n = new NotificationEntity();
        n.setNotificationId(id);
        n.setStatus(NotificationStatus.PROCESSING);
        n.setProcessingStartedAt(Instant.now());
        n.setProcessingToken(token);
        n.setAttemptCount(0);
        return n;
    }

    @Test
    void successMarksSentAndClearsProcessingState() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        boolean completed = completionService.complete(id, token, CompletionKind.SUCCESS, null, null);

        assertTrue(completed);
        assertEquals(NotificationStatus.SENT, n.getStatus());
        assertEquals(null, n.getProcessingStartedAt());
        assertEquals(null, n.getProcessingToken());
        assertEquals(1, n.getAttemptCount());
        verify(attemptRepository).save(any(NotificationAttemptEntity.class));
        verify(notificationRepository).save(n);
    }

    @Test
    void permanentFailureMarksFailed() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        boolean completed = completionService.complete(id, token, CompletionKind.PERMANENT,
                "TEMPLATE_NOT_FOUND", "Template missing");

        assertTrue(completed);
        assertEquals(NotificationStatus.FAILED, n.getStatus());
        assertEquals(1, n.getAttemptCount());
        verify(attemptRepository).save(any(NotificationAttemptEntity.class));
    }

    @Test
    void retryableFailureRequeuesWhenAttemptsRemain() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        boolean completed = completionService.complete(id, token, CompletionKind.RETRYABLE,
                null, "SMTP timeout");

        assertTrue(completed);
        assertEquals(NotificationStatus.PENDING, n.getStatus());
        assertEquals(1, n.getAttemptCount());
        verify(attemptRepository).save(any(NotificationAttemptEntity.class));
    }

    @Test
    void retryableFailureMarksFailedWhenMaxAttemptsReached() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);
        n.setAttemptCount(2); // Third attempt will exhaust

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        boolean completed = completionService.complete(id, token, CompletionKind.RETRYABLE,
                null, "SMTP timeout");

        assertTrue(completed);
        assertEquals(NotificationStatus.FAILED, n.getStatus());
        assertEquals(3, n.getAttemptCount());
        verify(attemptRepository).save(any(NotificationAttemptEntity.class));
    }

    @Test
    void recoveredRequeuesWhenAttemptsRemain() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        boolean completed = completionService.complete(id, token, CompletionKind.RECOVERED,
                "PROCESSING_TIMEOUT", "Recovered stale PROCESSING");

        assertTrue(completed);
        assertEquals(NotificationStatus.PENDING, n.getStatus());
        assertEquals(1, n.getAttemptCount());
        verify(attemptRepository).save(any(NotificationAttemptEntity.class));
    }

    @Test
    void recoveredMarksFailedWhenMaxAttemptsReached() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);
        n.setAttemptCount(2);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        boolean completed = completionService.complete(id, token, CompletionKind.RECOVERED,
                "PROCESSING_TIMEOUT", "Recovered stale PROCESSING");

        assertTrue(completed);
        assertEquals(NotificationStatus.FAILED, n.getStatus());
        assertEquals(3, n.getAttemptCount());
    }

    @Test
    void fenceLostWhenStatusNotProcessing() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);
        n.setStatus(NotificationStatus.PENDING); // Wrong status

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        boolean completed = completionService.complete(id, token, CompletionKind.SUCCESS, null, null);

        assertFalse(completed);
        verify(attemptRepository, never()).save(any());
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void fenceLostWhenTokenMismatch() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        UUID wrongToken = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        boolean completed = completionService.complete(id, wrongToken, CompletionKind.SUCCESS, null, null);

        assertFalse(completed);
        verify(attemptRepository, never()).save(any());
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void fenceLostWhenNotificationNotFound() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.empty());

        boolean completed = completionService.complete(id, token, CompletionKind.SUCCESS, null, null);

        assertFalse(completed);
    }

    @Test
    void attemptStatusCorrectForEachCompletionKind() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();

        ArgumentCaptor<NotificationAttemptEntity> captor = ArgumentCaptor.forClass(NotificationAttemptEntity.class);

        when(notificationRepository.findByNotificationIdForUpdate(id))
                .thenReturn(Optional.of(processingNotification(id, token)));
        completionService.complete(id, token, CompletionKind.SUCCESS, null, null);
        verify(attemptRepository).save(captor.capture());
        assertEquals(AttemptStatus.SUCCESS, captor.getValue().getAttemptStatus());

        reset(attemptRepository);
        when(notificationRepository.findByNotificationIdForUpdate(id))
                .thenReturn(Optional.of(processingNotification(id, token)));
        completionService.complete(id, token, CompletionKind.PERMANENT, "CODE", "msg");
        verify(attemptRepository).save(captor.capture());
        assertEquals(AttemptStatus.PERMANENT_FAILURE, captor.getValue().getAttemptStatus());

        reset(attemptRepository);
        when(notificationRepository.findByNotificationIdForUpdate(id))
                .thenReturn(Optional.of(processingNotification(id, token)));
        completionService.complete(id, token, CompletionKind.RETRYABLE, null, "msg");
        verify(attemptRepository).save(captor.capture());
        assertEquals(AttemptStatus.RETRYABLE_FAILURE, captor.getValue().getAttemptStatus());

        reset(attemptRepository);
        when(notificationRepository.findByNotificationIdForUpdate(id))
                .thenReturn(Optional.of(processingNotification(id, token)));
        completionService.complete(id, token, CompletionKind.RECOVERED, "PROCESSING_TIMEOUT", "msg");
        verify(attemptRepository).save(captor.capture());
        assertEquals(AttemptStatus.RETRYABLE_FAILURE, captor.getValue().getAttemptStatus());
    }

    // ---- Exponential backoff ----

    /**
     * nextAttemptAt is computed as Instant.now() + backoff inside complete().
     * Bracket the call with before/after instants so the assertion is
     * deterministic without injecting a clock.
     */
    private void assertNextAttemptDelay(NotificationEntity n, long expectedBackoffMs) {
        Instant before = Instant.now();
        completionService.complete(n.getNotificationId(), n.getProcessingToken(),
                CompletionKind.RETRYABLE, null, "SMTP timeout");
        Instant after = Instant.now();

        assertEquals(NotificationStatus.PENDING, n.getStatus());
        assertNotNull(n.getNextAttemptAt());
        // nextAttemptAt = (some instant in [before, after]) + expectedBackoffMs
        assertFalse(n.getNextAttemptAt().isBefore(before.plusMillis(expectedBackoffMs)),
                "nextAttemptAt earlier than expected backoff");
        assertFalse(n.getNextAttemptAt().isAfter(after.plusMillis(expectedBackoffMs)),
                "nextAttemptAt later than expected backoff");
    }

    @Test
    void retryableFailureAppliesExponentialBackoff() {
        // Keep all sampled attempts below the exhaustion threshold.
        properties.getWorker().setMaxAttempts(10);
        // base=1000ms -> attempt 1: 1000, attempt 2: 2000, attempt 3: 4000
        long[] expected = {1000, 2000, 4000};
        for (int i = 0; i < expected.length; i++) {
            UUID id = UUID.randomUUID();
            UUID token = UUID.randomUUID();
            NotificationEntity n = processingNotification(id, token);
            n.setAttemptCount(i);
            when(notificationRepository.findByNotificationIdForUpdate(id))
                    .thenReturn(Optional.of(n));

            assertNextAttemptDelay(n, expected[i]);
        }
    }

    @Test
    void retryableFailureBackoffNeverExceedsConfiguredMaximum() {
        properties.getWorker().setBackoffBaseMs(1_000_000);
        properties.getWorker().setBackoffMaxMs(5000);

        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);
        // attemptNumber=1 would compute 1_000_000ms uncapped; must clamp to 5000.
        when(notificationRepository.findByNotificationIdForUpdate(id))
                .thenReturn(Optional.of(n));

        assertNextAttemptDelay(n, 5000);
    }

    // ---- Attempt-history consistency ----

    @Test
    void recordedAttemptNumberMatchesIncrementedAttemptCount() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);
        n.setAttemptCount(1);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        completionService.complete(id, token, CompletionKind.RETRYABLE, null, "SMTP timeout");

        assertEquals(2, n.getAttemptCount());
        ArgumentCaptor<NotificationAttemptEntity> captor =
                ArgumentCaptor.forClass(NotificationAttemptEntity.class);
        verify(attemptRepository).save(captor.capture());
        assertEquals(2, captor.getValue().getAttemptNumber());
    }

    @Test
    void successfulCompletionRecordsExactlyOneAttempt() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        completionService.complete(id, token, CompletionKind.SUCCESS, null, null);

        verify(attemptRepository, times(1)).save(any(NotificationAttemptEntity.class));
    }

    @Test
    void fenceLostCompletionAddsNoAttemptRecord() {
        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        UUID staleToken = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        // First completion succeeds and records one attempt.
        completionService.complete(id, token, CompletionKind.SUCCESS, null, null);
        verify(attemptRepository, times(1)).save(any(NotificationAttemptEntity.class));

        // A stale worker holding an old token must not add another record.
        boolean completed = completionService.complete(id, staleToken,
                CompletionKind.RETRYABLE, null, "late failure");

        assertFalse(completed);
        verify(attemptRepository, times(1)).save(any(NotificationAttemptEntity.class));
        verify(notificationRepository, times(1)).save(any(NotificationEntity.class));
    }

    // ---- Maximum-attempt edge case ----

    @Test
    void maxAttemptsOneFailsOnFirstRetryableFailure() {
        properties.getWorker().setMaxAttempts(1);

        UUID id = UUID.randomUUID();
        UUID token = UUID.randomUUID();
        NotificationEntity n = processingNotification(id, token);

        when(notificationRepository.findByNotificationIdForUpdate(id)).thenReturn(Optional.of(n));

        boolean completed = completionService.complete(id, token, CompletionKind.RETRYABLE,
                null, "SMTP timeout");

        assertTrue(completed);
        assertEquals(NotificationStatus.FAILED, n.getStatus());
        assertEquals(1, n.getAttemptCount());
        assertNull(n.getNextAttemptAt());
        verify(attemptRepository, times(1)).save(any(NotificationAttemptEntity.class));
    }
}
