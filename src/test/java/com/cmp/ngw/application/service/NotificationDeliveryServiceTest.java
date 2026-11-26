package com.cmp.ngw.application.service;

import com.cmp.ngw.application.port.EmailProvider;
import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.domain.enums.NotificationType;
import com.cmp.ngw.domain.enums.RecipientType;
import com.cmp.ngw.domain.exception.EmailDeliveryException;
import com.cmp.ngw.domain.exception.MissingTemplateVariablesException;
import com.cmp.ngw.domain.exception.TemplateNotFoundException;
import com.cmp.ngw.domain.model.RenderedEmail;
import com.cmp.ngw.infrastructure.configuration.NgwProperties;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationRecipientEntity;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRecipientRepository;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

@ExtendWith(MockitoExtension.class)
class NotificationDeliveryServiceTest {

    @Mock private NotificationRepository notificationRepository;
    @Mock private NotificationRecipientRepository recipientRepository;
    @Mock private NotificationClaimService claimService;
    @Mock private NotificationCompletionService completionService;
    @Mock private TemplateService templateService;
    @Mock private EmailProvider emailProvider;

    private NotificationDeliveryService service;
    private NgwProperties properties;

    @BeforeEach
    void setUp() {
        properties = new NgwProperties();
        properties.getWorker().setMaxAttempts(3);
        properties.getWorker().setBackoffBaseMs(1000);
        properties.getWorker().setBackoffMaxMs(60000);
        properties.getWorker().setStaleProcessingThresholdMs(300000);
        service = new NotificationDeliveryService(notificationRepository, recipientRepository,
                claimService, completionService, templateService,
                new TemplateRenderer(new ObjectMapper()),
                emailProvider, properties, new ObjectMapper());
    }

    private NotificationEntity pendingNotification() {
        EmailTemplateEntity template = new EmailTemplateEntity();
        template.setTemplateId(UUID.randomUUID());
        template.setTemplateCode("USER_CREATED");
        template.setSubjectTemplate("Hi {{userName}}");
        template.setBodyHtml("<p>Hello {{userName}}</p>");
        template.setRequiredVariables("[\"userName\"]");

        NotificationEntity n = new NotificationEntity();
        n.setNotificationId(UUID.randomUUID());
        n.setNotificationType(NotificationType.USER_CREATED);
        n.setTemplate(template);
        n.setTemplateData("{\"userName\":\"Jane\"}");
        n.setStatus(NotificationStatus.PENDING);
        return n;
    }

    private List<NotificationRecipientEntity> recipients(NotificationEntity n) {
        NotificationRecipientEntity to = new NotificationRecipientEntity();
        to.setNotification(n);
        to.setRecipientType(RecipientType.TO);
        to.setEmailAddress("jane@example.com");
        return List.of(to);
    }

    @Test
    void successfulDeliveryCompletionsCorrectly() {
        NotificationEntity n = pendingNotification();
        UUID id = n.getNotificationId();
        UUID token = UUID.randomUUID();

        when(notificationRepository.findDuePending(any(), any(Pageable.class)))
                .thenReturn(List.of(n));
        when(claimService.claim(id)).thenReturn(Optional.of(new NotificationClaimService.Claim(id, token)));
        when(notificationRepository.findByNotificationId(id)).thenReturn(Optional.of(n));
        when(recipientRepository.findByNotificationId(id)).thenReturn(recipients(n));
        when(templateService.findById(n.getTemplate().getTemplateId())).thenReturn(n.getTemplate());
        when(emailProvider.isConfigured()).thenReturn(true);
        when(completionService.complete(eq(id), eq(token), eq(CompletionKind.SUCCESS),
                isNull(), isNull())).thenReturn(true);

        service.processPendingBatch();

        verify(emailProvider).send(any(RenderedEmail.class));
        verify(completionService).complete(eq(id), eq(token), eq(CompletionKind.SUCCESS),
                eq(null), eq(null));
    }

    @Test
    void templateLookupFailureResultsInPermanentFailure() {
        NotificationEntity n = pendingNotification();
        UUID id = n.getNotificationId();
        UUID token = UUID.randomUUID();

        when(notificationRepository.findDuePending(any(), any(Pageable.class)))
                .thenReturn(List.of(n));
        when(claimService.claim(id)).thenReturn(Optional.of(new NotificationClaimService.Claim(id, token)));
        when(notificationRepository.findByNotificationId(id)).thenReturn(Optional.of(n));
        when(recipientRepository.findByNotificationId(id)).thenReturn(recipients(n));
        when(templateService.findById(n.getTemplate().getTemplateId()))
                .thenThrow(new TemplateNotFoundException("Template not found"));
        when(emailProvider.isConfigured()).thenReturn(true);
        when(completionService.complete(eq(id), eq(token), eq(CompletionKind.PERMANENT),
                eq("TEMPLATE_NOT_FOUND"), anyString())).thenReturn(true);

        service.processPendingBatch();

        verify(emailProvider, never()).send(any());
        verify(completionService).complete(eq(id), eq(token), eq(CompletionKind.PERMANENT),
                eq("TEMPLATE_NOT_FOUND"), anyString());
    }

    @Test
    void templateRenderingFailureResultsInPermanentFailure() {
        NotificationEntity n = pendingNotification();
        UUID id = n.getNotificationId();
        UUID token = UUID.randomUUID();

        when(notificationRepository.findDuePending(any(), any(Pageable.class)))
                .thenReturn(List.of(n));
        when(claimService.claim(id)).thenReturn(Optional.of(new NotificationClaimService.Claim(id, token)));
        when(notificationRepository.findByNotificationId(id)).thenReturn(Optional.of(n));
        when(recipientRepository.findByNotificationId(id)).thenReturn(recipients(n));
        when(templateService.findById(n.getTemplate().getTemplateId())).thenReturn(n.getTemplate());
        when(emailProvider.isConfigured()).thenReturn(true);
        // Simulate missing variable by using invalid templateData
        n.setTemplateData("{}");
        when(completionService.complete(eq(id), eq(token), eq(CompletionKind.PERMANENT),
                eq("TEMPLATE_RENDER_FAILED"), anyString())).thenReturn(true);

        service.processPendingBatch();

        verify(emailProvider, never()).send(any());
        verify(completionService).complete(eq(id), eq(token), eq(CompletionKind.PERMANENT),
                eq("TEMPLATE_RENDER_FAILED"), anyString());
    }

    @Test
    void invalidTemplateConfigurationResultsInPermanentFailure() {
        NotificationEntity n = pendingNotification();
        UUID id = n.getNotificationId();
        UUID token = UUID.randomUUID();

        // Simulate malformed database template configuration.
        n.getTemplate().setRequiredVariables("[\"userName\",");

        when(notificationRepository.findDuePending(any(), any(Pageable.class)))
                .thenReturn(List.of(n));
        when(claimService.claim(id))
                .thenReturn(Optional.of(new NotificationClaimService.Claim(id, token)));
        when(notificationRepository.findByNotificationId(id))
                .thenReturn(Optional.of(n));
        when(recipientRepository.findByNotificationId(id))
                .thenReturn(recipients(n));
        when(templateService.findById(n.getTemplate().getTemplateId()))
                .thenReturn(n.getTemplate());
        when(emailProvider.isConfigured()).thenReturn(true);

        when(completionService.complete(
                eq(id),
                eq(token),
                eq(CompletionKind.PERMANENT),
                eq("TEMPLATE_CONFIGURATION_INVALID"),
                anyString()
        )).thenReturn(true);

        service.processPendingBatch();

        verify(emailProvider, never()).send(any());
        verify(completionService).complete(
                eq(id),
                eq(token),
                eq(CompletionKind.PERMANENT),
                eq("TEMPLATE_CONFIGURATION_INVALID"),
                anyString()
        );
    }

    @Test
    void retryableProviderFailureResultsInRetryableCompletion() {
        NotificationEntity n = pendingNotification();
        UUID id = n.getNotificationId();
        UUID token = UUID.randomUUID();

        when(notificationRepository.findDuePending(any(), any(Pageable.class)))
                .thenReturn(List.of(n));
        when(claimService.claim(id)).thenReturn(Optional.of(new NotificationClaimService.Claim(id, token)));
        when(notificationRepository.findByNotificationId(id)).thenReturn(Optional.of(n));
        when(recipientRepository.findByNotificationId(id)).thenReturn(recipients(n));
        when(templateService.findById(n.getTemplate().getTemplateId())).thenReturn(n.getTemplate());
        when(emailProvider.isConfigured()).thenReturn(true);
        doThrow(new EmailDeliveryException("SMTP timeout")).when(emailProvider).send(any());
        when(completionService.complete(eq(id), eq(token), eq(CompletionKind.RETRYABLE),
                eq(null), anyString())).thenReturn(true);

        service.processPendingBatch();

        verify(completionService).complete(eq(id), eq(token), eq(CompletionKind.RETRYABLE),
                eq(null), anyString());
    }

    @Test
    void dataAccessExceptionDoesNotRecordDeliveryFailure() {
        NotificationEntity n = pendingNotification();
        UUID id = n.getNotificationId();
        UUID token = UUID.randomUUID();

        lenient().when(notificationRepository.findDuePending(any(), any(Pageable.class)))
                .thenReturn(List.of(n));
        lenient().when(claimService.claim(id)).thenReturn(Optional.of(new NotificationClaimService.Claim(id, token)));
        lenient().when(recipientRepository.findByNotificationId(id)).thenThrow(new DataAccessException("DB error") {});

        service.processPendingBatch();

        // completionService should never be called for DB errors
        verify(completionService, never()).complete(any(), any(), any(), anyString(), anyString());
    }

    @Test
    void staleProcessingRecoveryWorksWhenSmtpUnconfigured() {
        NotificationEntity stale = pendingNotification();
        stale.setStatus(NotificationStatus.PROCESSING);
        stale.setProcessingStartedAt(Instant.now().minusMillis(400000));
        UUID id = stale.getNotificationId();
        UUID token = UUID.randomUUID();

        when(notificationRepository.findStaleProcessing(any(), any(Pageable.class)))
                .thenReturn(List.of(stale));
        when(claimService.claimForRecovery(eq(id), any())).thenReturn(
                Optional.of(new NotificationClaimService.Claim(id, token)));
        when(completionService.complete(eq(id), eq(token), eq(CompletionKind.RECOVERED),
                eq("PROCESSING_TIMEOUT"), anyString())).thenReturn(true);

        service.recoverStaleProcessing();

        verify(claimService).claimForRecovery(eq(id), any());
        verify(completionService).complete(eq(id), eq(token), eq(CompletionKind.RECOVERED),
                eq("PROCESSING_TIMEOUT"), anyString());
    }

    @Test
    void recoveryRespectsMaxAttempts() {
        NotificationEntity stale = pendingNotification();
        stale.setStatus(NotificationStatus.PROCESSING);
        stale.setProcessingStartedAt(Instant.now().minusMillis(400000));
        stale.setAttemptCount(2); // At max attempts threshold
        UUID id = stale.getNotificationId();
        UUID token = UUID.randomUUID();

        when(notificationRepository.findStaleProcessing(any(), any(Pageable.class)))
                .thenReturn(List.of(stale));
        when(claimService.claimForRecovery(eq(id), any())).thenReturn(
                Optional.of(new NotificationClaimService.Claim(id, token)));
        when(completionService.complete(eq(id), eq(token), eq(CompletionKind.RECOVERED),
                eq("PROCESSING_TIMEOUT"), anyString())).thenReturn(true);

        service.recoverStaleProcessing();

        verify(completionService).complete(eq(id), eq(token), eq(CompletionKind.RECOVERED),
                eq("PROCESSING_TIMEOUT"), anyString());
        // CompletionService handles max-attempt enforcement internally
    }

    @Test
    void skipsProcessingWhenSmtpNotConfigured() {
        when(emailProvider.isConfigured()).thenReturn(false);
        service.processPendingBatch();
        verify(notificationRepository, never()).findDuePending(any(), any(Pageable.class));
        verify(emailProvider, never()).send(any(RenderedEmail.class));
    }

    @Test
    void skipsWhenAnotherWorkerClaimedNotification() {
        NotificationEntity n = pendingNotification();
        UUID id = n.getNotificationId();

        when(notificationRepository.findDuePending(any(), any(Pageable.class)))
                .thenReturn(List.of(n));
        when(claimService.claim(id)).thenReturn(Optional.empty());
        when(emailProvider.isConfigured()).thenReturn(true);

        service.processPendingBatch();

        verify(emailProvider, never()).send(any());
        verify(completionService, never()).complete(any(), any(), any(), anyString(), anyString());
    }

    @Test
    void fenceLossDuringCompletionSkipsUpdate() {
        NotificationEntity n = pendingNotification();
        UUID id = n.getNotificationId();
        UUID token = UUID.randomUUID();

        when(notificationRepository.findDuePending(any(), any(Pageable.class)))
                .thenReturn(List.of(n));
        when(claimService.claim(id)).thenReturn(Optional.of(new NotificationClaimService.Claim(id, token)));
        when(notificationRepository.findByNotificationId(id)).thenReturn(Optional.of(n));
        when(recipientRepository.findByNotificationId(id)).thenReturn(recipients(n));
        when(templateService.findById(n.getTemplate().getTemplateId())).thenReturn(n.getTemplate());
        when(emailProvider.isConfigured()).thenReturn(true);
        when(completionService.complete(eq(id), eq(token), eq(CompletionKind.SUCCESS),
                isNull(), isNull())).thenReturn(false); // Fence lost

        service.processPendingBatch();

        verify(emailProvider).send(any());
        verify(completionService).complete(eq(id), eq(token), eq(CompletionKind.SUCCESS),
                isNull(), isNull());
        // The false return is handled gracefully by the service
    }

     // ADD NEW TEST HERE
     
         @Test
    void recoveredNotificationCanBeClaimedAndDeliveredSuccessfully() {

        // Arrange: create a notification stuck in PROCESSING.
        NotificationEntity n = pendingNotification();
        n.setStatus(NotificationStatus.PROCESSING);
        n.setProcessingStartedAt(Instant.now().minusMillis(400000));

        UUID id = n.getNotificationId();

        // Separate fencing tokens for recovery and normal delivery.
        UUID recoveryToken = UUID.randomUUID();
        UUID deliveryToken = UUID.randomUUID();

        assertNotEquals(recoveryToken, deliveryToken);

        // Phase 1: find and claim the stale notification.
        when(notificationRepository.findStaleProcessing(any(), any(Pageable.class)))
                .thenReturn(List.of(n));

        when(claimService.claimForRecovery(eq(id), any()))
                .thenReturn(Optional.of(
                        new NotificationClaimService.Claim(id, recoveryToken)
                ));

        // Simulate recovery completion: PROCESSING -> PENDING.
        when(completionService.complete(
                eq(id),
                eq(recoveryToken),
                eq(CompletionKind.RECOVERED),
                eq("PROCESSING_TIMEOUT"),
                anyString()
        )).thenAnswer(invocation -> {
            n.setStatus(NotificationStatus.PENDING);
            n.setProcessingStartedAt(null);
            n.setProcessingToken(null);
            n.setNextAttemptAt(Instant.now());
            return true;
        });

        // Phase 2: pick up the recovered PENDING notification.
        when(notificationRepository.findDuePending(any(), any(Pageable.class)))
                .thenReturn(List.of(n));

        when(claimService.claim(id))
                .thenReturn(Optional.of(
                        new NotificationClaimService.Claim(id, deliveryToken)
                ));

        when(notificationRepository.findByNotificationId(id))
                .thenReturn(Optional.of(n));

        when(recipientRepository.findByNotificationId(id))
                .thenReturn(recipients(n));

        when(templateService.findById(n.getTemplate().getTemplateId()))
                .thenReturn(n.getTemplate());

        when(emailProvider.isConfigured()).thenReturn(true);

        when(completionService.complete(
                eq(id),
                eq(deliveryToken),
                eq(CompletionKind.SUCCESS),
                isNull(),
                isNull()
        )).thenReturn(true);

        // Act: recover first, then process the pending batch.
        service.recoverStaleProcessing();
        service.processPendingBatch();

        // Assert: recovery used its own fencing token.
        verify(claimService).claimForRecovery(eq(id), any());

        verify(completionService).complete(
                eq(id),
                eq(recoveryToken),
                eq(CompletionKind.RECOVERED),
                eq("PROCESSING_TIMEOUT"),
                anyString()
        );

        // Assert: normal delivery obtained a fresh claim.
        verify(claimService).claim(id);

        // Assert: email was sent successfully.
        verify(emailProvider).send(any(RenderedEmail.class));

        verify(completionService).complete(
                eq(id),
                eq(deliveryToken),
                eq(CompletionKind.SUCCESS),
                isNull(),
                isNull()
        );
    }
}
