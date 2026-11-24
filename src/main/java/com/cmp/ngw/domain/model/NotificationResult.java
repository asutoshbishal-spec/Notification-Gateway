package com.cmp.ngw.domain.model;

import com.cmp.ngw.domain.enums.NotificationStatus;

import java.time.Instant;
import java.util.UUID;

public record NotificationResult(
        UUID notificationId,
        String notificationType,
        String referenceId,
        NotificationStatus status,
        Instant requestTimestamp,
        boolean duplicate) {
}
