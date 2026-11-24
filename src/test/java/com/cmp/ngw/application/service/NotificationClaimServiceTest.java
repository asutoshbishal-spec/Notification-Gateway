package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationClaimServiceTest {

    @Mock private NotificationRepository notificationRepository;

    private NotificationClaimService claimService;

    @BeforeEach
    void setUp() {
        claimService = new NotificationClaimService(notificationRepository);
    }

    @Test
    void claimSucceedsWhenPending() {
        UUID id = UUID.randomUUID();
        when(notificationRepository.claimForProcessing(eq(id), any(Instant.class), any(UUID.class)))
                .thenReturn(1);

        Optional<NotificationClaimService.Claim> claim = claimService.claim(id);

        assertTrue(claim.isPresent());
        assertEquals(id, claim.get().notificationId());
        verify(notificationRepository).claimForProcessing(eq(id), any(Instant.class), any(UUID.class));
    }

    @Test
    void claimFailsWhenAlreadyClaimed() {
        UUID id = UUID.randomUUID();
        when(notificationRepository.claimForProcessing(eq(id), any(Instant.class), any(UUID.class)))
                .thenReturn(0);

        Optional<NotificationClaimService.Claim> claim = claimService.claim(id);

        assertTrue(claim.isEmpty());
    }

    @Test
    void claimForRecoverySucceedsWhenStale() {
        UUID id = UUID.randomUUID();
        Instant cutoff = Instant.now().minusMillis(300000);
        when(notificationRepository.claimForRecovery(eq(id), eq(cutoff), any(Instant.class), any(UUID.class)))
                .thenReturn(1);

        Optional<NotificationClaimService.Claim> claim = claimService.claimForRecovery(id, cutoff);

        assertTrue(claim.isPresent());
        assertEquals(id, claim.get().notificationId());
    }

    @Test
    void claimForRecoveryFailsWhenAlreadyRecovered() {
        UUID id = UUID.randomUUID();
        Instant cutoff = Instant.now().minusMillis(300000);
        when(notificationRepository.claimForRecovery(eq(id), eq(cutoff), any(Instant.class), any(UUID.class)))
                .thenReturn(0);

        Optional<NotificationClaimService.Claim> claim = claimService.claimForRecovery(id, cutoff);

        assertTrue(claim.isEmpty());
    }
}
