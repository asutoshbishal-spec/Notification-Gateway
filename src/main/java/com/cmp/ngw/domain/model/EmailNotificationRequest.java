package com.cmp.ngw.domain.model;

import com.cmp.ngw.domain.enums.NotificationType;
import com.cmp.ngw.domain.enums.RecipientType;

import java.util.List;
import java.util.Map;

/**
 * Transport-agnostic notification request. Both the REST dispatcher and a
 * future Kafka dispatcher build this object and hand it to the
 * NotificationService.
 */
public record EmailNotificationRequest(
        NotificationType notificationType,
        List<Recipient> recipients,
        Map<String, String> templateData,
        String referenceId,
        String clientId,
        String idempotencyKey) {

    public record Recipient(RecipientType type, String emailAddress) {
    }
}
