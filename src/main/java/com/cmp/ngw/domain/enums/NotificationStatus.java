package com.cmp.ngw.domain.enums;

/**
 * Lifecycle status of a persisted notification.
 *
 * Valid transitions:
 *   PENDING    -> PROCESSING
 *   PROCESSING -> SENT | FAILED
 *   FAILED     -> PENDING   (re-queued for retry while attempts remain)
 *   SENT       -> (terminal)
 */
public enum NotificationStatus {
    PENDING,
    PROCESSING,
    SENT,
    FAILED
}
