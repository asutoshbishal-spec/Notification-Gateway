package com.cmp.ngw.application.service;

import com.cmp.ngw.application.port.EmailProvider;
import com.cmp.ngw.domain.enums.RecipientType;
import com.cmp.ngw.domain.exception.EmailDeliveryException;
import com.cmp.ngw.domain.exception.MissingTemplateVariablesException;
import com.cmp.ngw.domain.exception.TemplateConfigurationException;
import com.cmp.ngw.domain.exception.NotificationValidationException;
import com.cmp.ngw.domain.exception.TemplateNotFoundException;
import com.cmp.ngw.domain.model.RenderedEmail;
import com.cmp.ngw.infrastructure.configuration.NgwProperties;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationRecipientEntity;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRecipientRepository;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Orchestrates the three-phase delivery architecture.
 *
 * Phase 1: NotificationClaimService.claim() — durable PROCESSING claim with fencing token.
 * Phase 2: Prepare template, render, and invoke EmailProvider.send() — no transaction held.
 * Phase 3: NotificationCompletionService.complete() — fenced status + attempt-history update.
 *
 * Recovery: claimForRecovery() + complete(RECOVERED) reclaims stale PROCESSING rows.
 *
 * This service is non-transactional; it coordinates the transactional claim and completion services.
 */
@Service
public class NotificationDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(NotificationDeliveryService.class);

    private final NotificationRepository notificationRepository;
    private final NotificationRecipientRepository recipientRepository;
    private final NotificationClaimService claimService;
    private final NotificationCompletionService completionService;
    private final TemplateService templateService;
    private final TemplateRenderer templateRenderer;
    private final EmailProvider emailProvider;
    private final NgwProperties properties;
    private final tools.jackson.databind.ObjectMapper objectMapper;

    public NotificationDeliveryService(NotificationRepository notificationRepository,
                                       NotificationRecipientRepository recipientRepository,
                                       NotificationClaimService claimService,
                                       NotificationCompletionService completionService,
                                       TemplateService templateService,
                                       TemplateRenderer templateRenderer,
                                       EmailProvider emailProvider,
                                       NgwProperties properties,
                                       tools.jackson.databind.ObjectMapper objectMapper) {
        this.notificationRepository = notificationRepository;
        this.recipientRepository = recipientRepository;
        this.claimService = claimService;
        this.completionService = completionService;
        this.templateService = templateService;
        this.templateRenderer = templateRenderer;
        this.emailProvider = emailProvider;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * Claims and processes one batch of due PENDING notifications.
     * Safe for multiple worker instances: claiming is an atomic
     * PENDING -> PROCESSING update guarded by the current status.
     */
    public void processPendingBatch() {
        if (!emailProvider.isConfigured()) {
            // Never fake delivery: without SMTP the worker must not run.
            log.warn("Delivery skipped: SMTP configuration is not available.");
            return;
        }

        List<NotificationEntity> due = notificationRepository.findDuePending(
                Instant.now(), PageRequest.of(0, properties.getWorker().getBatchSize()));

        for (NotificationEntity candidate : due) {
            try {
                processOne(candidate.getNotificationId());
            } catch (RuntimeException e) {
                // Per-notification error handling: let one failure
                // not block the rest of the batch.
                log.error("Error processing notification {}: {}", candidate.getNotificationId(), e.toString());
            }
        }
    }

    /**
     * Orchestrates the three-phase delivery for a single notification.
     * Non-transactional; delegates to claim and completion services.
     */
    public void processOne(UUID notificationId) {
        MDC.put("notificationId", notificationId.toString());
        try {
            // Phase 1: durable claim
            Optional<NotificationClaimService.Claim> claim = claimService.claim(notificationId);
            if (claim.isEmpty()) {
                log.debug("Notification {} already claimed by another worker; skipping.", notificationId);
                return;
            }

            NotificationClaimService.Claim claimed = claim.get();
            UUID token = claimed.token();

            // Phase 2: prepare and send — no transaction held
            DeliveryOutcome outcome = attemptDelivery(notificationId);

            // Phase 3: fenced completion
            completionService.complete(notificationId, token, outcome.kind(),
                    outcome.errorCode(), outcome.errorMessage());

        } catch (DataAccessException e) {
            // Database failure during prepare: let PROCESSING persist for recovery.
            // Do not record a "delivery failure" attempt — that would be false data.
            log.error("Database error during delivery preparation for notification {}: {}",
                    notificationId, e.toString());
        } catch (RuntimeException e) {
            // Unexpected error: PROCESSING persists, recovery will handle.
            log.error("Unexpected error while processing notification {}: {}",
                    notificationId, e.toString());
        } finally {
            MDC.remove("notificationId");
        }
    }

    /**
     * Prepares the email and invokes the provider.
     * Returns the classified outcome for completion processing.
     * This runs outside any database transaction.
     */
    private DeliveryOutcome attemptDelivery(UUID notificationId) {
        NotificationEntity notification = notificationRepository.findByNotificationId(notificationId)
                .orElseThrow(() -> new IllegalStateException("Notification not found: " + notificationId));

        log.info("Delivery processing started for notification {} (type={}, attempt={})",
                notificationId, notification.getNotificationType(), notification.getAttemptCount() + 1);

        List<NotificationRecipientEntity> recipients = recipientRepository.findByNotificationId(notificationId);
        List<String> to = emailsOf(recipients, RecipientType.TO);
        List<String> cc = emailsOf(recipients, RecipientType.CC);
        List<String> bcc = emailsOf(recipients, RecipientType.BCC);

        // Template lookup
        EmailTemplateEntity template;
        try {
            template = templateService.findById(notification.getTemplate().getTemplateId());
        } catch (TemplateNotFoundException e) {
            log.error("Template not found for notification {}: {}", notificationId, e.getMessage());
            return new DeliveryOutcome(CompletionKind.PERMANENT, "TEMPLATE_NOT_FOUND", e.getMessage());
        }

        // Template rendering
        Map<String, String> data = templateDataOf(notification);
        RenderedEmail email;
        try {
            email = templateRenderer.render(template, data, to, cc, bcc);
               } catch (TemplateConfigurationException e) {
            log.error("Template configuration invalid for notification {}: {}",
                    notificationId, e.getMessage());

            return new DeliveryOutcome(
                    CompletionKind.PERMANENT,
                    "TEMPLATE_CONFIGURATION_INVALID",
                    e.getMessage());

        } catch (MissingTemplateVariablesException | NotificationValidationException e) {
            log.error("Template render failed for notification {}: {}",
                    notificationId, e.getMessage());

            return new DeliveryOutcome(
                    CompletionKind.PERMANENT,
                    "TEMPLATE_RENDER_FAILED",
                    e.getMessage());
        }

        // Provider send
        try {
            emailProvider.send(email);
            log.info("Delivery success. Notification {} will be marked SENT.", notificationId);
            return new DeliveryOutcome(CompletionKind.SUCCESS, null, null);
        } catch (EmailDeliveryException e) {
            log.warn("Provider delivery failed for notification {}: {}", notificationId, e.getMessage());
            return new DeliveryOutcome(CompletionKind.RETRYABLE, null, e.getMessage());
        }
    }

    /**
     * Recovers stale PROCESSING notifications.
     * Independent of SMTP availability — always reclaims rows so they
     * can transition to PENDING/FAILED correctly.
     */
    public void recoverStaleProcessing() {
        Instant cutoff = Instant.now().minusMillis(properties.getWorker().getStaleProcessingThresholdMs());
        List<NotificationEntity> stale = notificationRepository.findStaleProcessing(
                cutoff, PageRequest.of(0, properties.getWorker().getBatchSize()));

        for (NotificationEntity candidate : stale) {
            try {
                recoverOne(candidate.getNotificationId(), cutoff);
            } catch (RuntimeException e) {
                log.error("Error recovering notification {}: {}", candidate.getNotificationId(), e.toString());
            }
        }
    }

    private void recoverOne(UUID notificationId, Instant cutoff) {
        MDC.put("notificationId", notificationId.toString());
        try {
            // Phase 1: recovery claim (re-stamp with fresh token)
            Optional<NotificationClaimService.Claim> claim = claimService.claimForRecovery(notificationId, cutoff);
            if (claim.isEmpty()) {
                log.debug("Notification {} already recovered or finished; skipping.", notificationId);
                return;
            }

            UUID token = claim.get().token();

            // Phase 2: complete as RECOVERED
            completionService.complete(notificationId, token, CompletionKind.RECOVERED,
                    "PROCESSING_TIMEOUT", "Recovered stale PROCESSING notification");

        } finally {
            MDC.remove("notificationId");
        }
    }

    private List<String> emailsOf(List<NotificationRecipientEntity> recipients, RecipientType type) {
        return recipients.stream()
                .filter(r -> r.getRecipientType() == type)
                .map(NotificationRecipientEntity::getEmailAddress)
                .toList();
    }

    private Map<String, String> templateDataOf(NotificationEntity notification) {
        try {
            if (notification.getTemplateData() == null || notification.getTemplateData().isBlank()) {
                return Map.of();
            }
            return objectMapper.readValue(notification.getTemplateData(),
                    new tools.jackson.core.type.TypeReference<>() {});
        } catch (Exception e) {
            log.warn("Could not parse stored template_data for notification {}",
                    notification.getNotificationId());
            return Map.of();
        }
    }

    /** Encapsulates the outcome of phase 2 for completion processing. */
    private record DeliveryOutcome(CompletionKind kind, String errorCode, String errorMessage) {}
}
