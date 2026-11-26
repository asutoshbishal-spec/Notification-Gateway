package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.domain.enums.NotificationType;
import com.cmp.ngw.domain.enums.RecipientType;
import com.cmp.ngw.domain.exception.MissingTemplateVariablesException;
import com.cmp.ngw.domain.exception.NotificationValidationException;
import com.cmp.ngw.domain.exception.TemplateNotFoundException;
import com.cmp.ngw.domain.model.EmailNotificationRequest;
import com.cmp.ngw.domain.model.NotificationResult;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRecipientRepository;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import com.cmp.ngw.domain.exception.TemplateConfigurationException;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationRepository notificationRepository;
    @Mock
    private NotificationRecipientRepository recipientRepository;
    @Mock
    private TemplateService templateService;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService(notificationRepository, recipientRepository,
                templateService, new ObjectMapper());
    }

    private EmailNotificationRequest validRequest() {
        return new EmailNotificationRequest(
                NotificationType.PARTNER_ONBOARDING,
                List.of(
                        new EmailNotificationRequest.Recipient(RecipientType.TO, "admin@example.com"),
                        new EmailNotificationRequest.Recipient(RecipientType.CC, "support@example.com")),
                Map.of("partnerName", "ABC", "contactName", "John", "partnerId", "P1"),
                "PARTNER001", "cmp-module", "idem-1");
    }

    private EmailTemplateEntity activeTemplate() {
        EmailTemplateEntity t = new EmailTemplateEntity();
        t.setTemplateCode("PARTNER_ONBOARDING");
        t.setRequiredVariables("[\"partnerName\",\"contactName\",\"partnerId\"]");
        return t;
    }

    @Test
    void submitsAndPersistsPendingNotification() {
        when(templateService.resolveTemplate(NotificationType.PARTNER_ONBOARDING))
                .thenReturn(activeTemplate());
        when(notificationRepository.findByClientIdAndIdempotencyKey("cmp-module", "idem-1"))
                .thenReturn(Optional.empty());
        when(notificationRepository.save(any())).thenAnswer(inv -> {
            NotificationEntity n = inv.getArgument(0);
            n.setNotificationId(UUID.randomUUID());
            return n;
        });

        NotificationResult result = service.submit(validRequest());

        assertEquals(NotificationStatus.PENDING, result.status());
        assertEquals("PARTNER_ONBOARDING", result.notificationType());
        ArgumentCaptor<NotificationEntity> captor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationRepository).save(captor.capture());
        assertEquals(NotificationStatus.PENDING, captor.getValue().getStatus());
        verify(recipientRepository).saveAll(any());
    }

    @Test
    void returnsExistingNotificationOnDuplicateIdempotencyKey() {
        NotificationEntity existing = new NotificationEntity();
        existing.setNotificationType(NotificationType.PARTNER_ONBOARDING);
        existing.setStatus(NotificationStatus.PENDING);
        when(templateService.resolveTemplate(any())).thenReturn(activeTemplate());
        when(notificationRepository.findByClientIdAndIdempotencyKey("cmp-module", "idem-1"))
                .thenReturn(Optional.of(existing));

        NotificationResult result = service.submit(validRequest());

        assertTrue(result.duplicate());
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void rejectsWhenNoRecipients() {
        EmailNotificationRequest request = new EmailNotificationRequest(
                NotificationType.USER_CREATED, List.of(), Map.of(), null, null, null);
        assertThrows(NotificationValidationException.class, () -> service.submit(request));
    }

    @Test
    void rejectsInvalidEmailAddress() {
        EmailNotificationRequest request = new EmailNotificationRequest(
                NotificationType.USER_CREATED,
                List.of(new EmailNotificationRequest.Recipient(RecipientType.TO, "not-an-email")),
                Map.of(), null, null, null);
        assertThrows(NotificationValidationException.class, () -> service.submit(request));
    }

    @Test
    void propagatesMissingTemplate() {
        when(templateService.resolveTemplate(any()))
                .thenThrow(new TemplateNotFoundException("no template"));
        assertThrows(TemplateNotFoundException.class, () -> service.submit(validRequest()));
    }

    @Test
    void propagatesMissingVariables() {
        when(templateService.resolveTemplate(any())).thenReturn(activeTemplate());
        doThrow(new MissingTemplateVariablesException("missing vars", List.of("partnerId")))
                .when(templateService).validateVariables(any(), any());
        EmailNotificationRequest request = new EmailNotificationRequest(
                NotificationType.PARTNER_ONBOARDING,
                List.of(new EmailNotificationRequest.Recipient(RecipientType.TO, "a@b.com")),
                Map.of("partnerName", "ABC"), null, null, null);
        assertThrows(MissingTemplateVariablesException.class, () -> service.submit(request));
    }

    @Test
    void generatesIdempotencyKeyWhenAbsent() {
        when(templateService.resolveTemplate(any())).thenReturn(activeTemplate());
        when(notificationRepository.findByClientIdAndIdempotencyKey(any(), any()))
                .thenReturn(Optional.empty());
        when(notificationRepository.save(any())).thenAnswer(inv -> {
            NotificationEntity n = inv.getArgument(0);
            n.setNotificationId(UUID.randomUUID());
            return n;
        });

        EmailNotificationRequest request = new EmailNotificationRequest(
                NotificationType.USER_CREATED,
                List.of(new EmailNotificationRequest.Recipient(RecipientType.TO, "a@b.com")),
                Map.of(), null, null, null);
        service.submit(request);

        ArgumentCaptor<NotificationEntity> captor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationRepository).save(captor.capture());
        assertTrue(captor.getValue().getIdempotencyKey() != null
                && !captor.getValue().getIdempotencyKey().isBlank());
        assertEquals("default", captor.getValue().getClientId());
    }

    @Test
    void handlesIdempotencyRaceViaConstraintViolation() {
        when(templateService.resolveTemplate(any())).thenReturn(activeTemplate());
        when(notificationRepository.findByClientIdAndIdempotencyKey("cmp-module", "idem-1"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(persisted()));
        when(notificationRepository.save(any()))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        NotificationResult result = service.submit(validRequest());
        assertTrue(result.duplicate());
    }

    private NotificationEntity persisted() {
        NotificationEntity n = new NotificationEntity();
        n.setNotificationType(NotificationType.PARTNER_ONBOARDING);
        n.setStatus(NotificationStatus.PENDING);
        n.setIdempotencyKey("idem-1");
        n.setClientId("cmp-module");
        return n;
    }

    @Test
    void rejectsInvalidTemplateConfigurationBeforePersistence() {
        when(templateService.resolveTemplate(NotificationType.PARTNER_ONBOARDING))
                .thenReturn(activeTemplate());

        doThrow(new TemplateConfigurationException(
                "Invalid required_variables configuration"))
                .when(templateService).validateVariables(any(), any());

        assertThrows(
                TemplateConfigurationException.class,
                () -> service.submit(validRequest()));

        verify(notificationRepository, never()).save(any());
        verify(recipientRepository, never()).saveAll(any());
    }
}
