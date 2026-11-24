package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.domain.enums.NotificationType;
import com.cmp.ngw.domain.enums.RecipientType;
import com.cmp.ngw.domain.exception.NotificationNotFoundException;
import com.cmp.ngw.domain.exception.NotificationValidationException;
import com.cmp.ngw.domain.model.EmailNotificationRequest;
import com.cmp.ngw.domain.model.NotificationResult;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationRecipientEntity;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRecipientRepository;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Core application service for the Notification Gateway.
 *
 * Transport-agnostic: invoked by any NotificationDispatcher
 * (REST today, Kafka in the future). Handles validation, template
 * resolution, idempotent persistence and status queries.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final int MAX_REFERENCE_RESULTS = 100;

    private final NotificationRepository notificationRepository;
    private final NotificationRecipientRepository recipientRepository;
    private final TemplateService templateService;
    private final ObjectMapper objectMapper;

    public NotificationService(NotificationRepository notificationRepository,
                               NotificationRecipientRepository recipientRepository,
                               TemplateService templateService,
                               ObjectMapper objectMapper) {
        this.notificationRepository = notificationRepository;
        this.recipientRepository = recipientRepository;
        this.templateService = templateService;
        this.objectMapper = objectMapper;
    }

    /**
     * Validates, resolves the template and persists a PENDING notification.
     * Idempotent on (clientId, idempotencyKey).
     */
    @Transactional
    public NotificationResult submit(EmailNotificationRequest request) {
        log.info("Incoming notification request received. Type: {}", request.notificationType());
        log.info("Request validation started.");

        validateRequest(request);
        log.info("Request validation successful.");

        EmailTemplateEntity template = templateService.resolveTemplate(request.notificationType());
        templateService.validateVariables(template, request.templateData());

        String clientId = request.clientId() == null || request.clientId().isBlank()
                ? "default" : request.clientId();
        String idempotencyKey = request.idempotencyKey() == null || request.idempotencyKey().isBlank()
                ? UUID.randomUUID().toString() : request.idempotencyKey();

        var existing = notificationRepository.findByClientIdAndIdempotencyKey(clientId, idempotencyKey);
        if (existing.isPresent()) {
            NotificationEntity dup = existing.get();
            log.info("Duplicate request detected for idempotency key. "
                    + "Returning existing notification: {}", dup.getNotificationId());
            return toResult(dup, true);
        }

        NotificationEntity notification = new NotificationEntity();
        notification.setNotificationType(request.notificationType());
        notification.setTemplate(template);
        notification.setReferenceId(request.referenceId());
        notification.setClientId(clientId);
        notification.setIdempotencyKey(idempotencyKey);
        notification.setStatus(NotificationStatus.PENDING);
        notification.setTemplateData(toJson(request.templateData()));

        try {
            notification = notificationRepository.save(notification);
        } catch (DataIntegrityViolationException e) {
            // Lost an idempotency race - another request persisted first.
            return notificationRepository
                    .findByClientIdAndIdempotencyKey(clientId, idempotencyKey)
                    .map(n -> toResult(n, true))
                    .orElseThrow(() -> e);
        }

        UUID notificationId = notification.getNotificationId();
        List<NotificationRecipientEntity> recipients = new ArrayList<>();
        for (EmailNotificationRequest.Recipient r : request.recipients()) {
            NotificationRecipientEntity entity = new NotificationRecipientEntity();
            entity.setNotification(notification);
            entity.setRecipientType(r.type());
            entity.setEmailAddress(r.emailAddress());
            recipients.add(entity);
        }
        recipientRepository.saveAll(recipients);

        log.info("Notification persisted successfully. Notification ID: {}. Status: PENDING.",
                notificationId);
        MDC.put("notificationId", notificationId.toString());
        return toResult(notification, false);
    }

    @Transactional(readOnly = true)
    public NotificationEntity getNotification(UUID notificationId) {
        return notificationRepository.findByNotificationId(notificationId)
                .orElseThrow(() -> new NotificationNotFoundException(
                        "Notification not found: " + notificationId));
    }

    @Transactional(readOnly = true)
    public List<NotificationEntity> listByReferenceId(String referenceId) {
        return notificationRepository.findByReferenceId(
                referenceId, PageRequest.of(0, MAX_REFERENCE_RESULTS));
    }

    @Transactional(readOnly = true)
    public List<NotificationRecipientEntity> getRecipients(UUID notificationId) {
        return recipientRepository.findByNotificationId(notificationId);
    }

    public String toJson(Map<String, String> data) {
        try {
            return objectMapper.writeValueAsString(data == null ? Map.of() : data);
        } catch (Exception e) {
            throw new NotificationValidationException("templateData is not serializable: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, String> fromJson(String json) {
        try {
            if (json == null || json.isBlank()) {
                return Map.of();
            }
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    NotificationResult toResult(NotificationEntity n, boolean duplicate) {
        return new NotificationResult(
                n.getNotificationId(),
                n.getNotificationType().name(),
                n.getReferenceId(),
                n.getStatus(),
                n.getRequestTimestamp(),
                duplicate);
    }

    private void validateRequest(EmailNotificationRequest request) {
        if (request == null || request.notificationType() == null) {
            throw new NotificationValidationException("notificationType is required");
        }
        List<EmailNotificationRequest.Recipient> recipients = request.recipients();
        if (recipients == null || recipients.isEmpty()) {
            throw new NotificationValidationException("At least one recipient is required");
        }
        for (EmailNotificationRequest.Recipient r : recipients) {
            if (r.type() == null) {
                throw new NotificationValidationException("recipient type is required for every recipient");
            }
            if (r.emailAddress() == null || !EMAIL_PATTERN.matcher(r.emailAddress()).matches()) {
                // Never echo the address back into logs/errors in full.
                throw new NotificationValidationException("Invalid email address supplied for recipient type " + r.type());
            }
        }
        if (!recipients.stream().anyMatch(r -> r.type() == RecipientType.TO)) {
            // CC/BCC-only requests are allowed by mail systems, but CMP
            // business flows always need a primary TO recipient.
            log.warn("Notification request has no TO recipient; only CC/BCC supplied.");
        }
    }
}
