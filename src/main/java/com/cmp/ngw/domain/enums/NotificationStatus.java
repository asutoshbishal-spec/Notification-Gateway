package com.cmp.ngw.domain.enums;

/**
 * Lifecycle status of a persisted notification.
 *
 * Valid transitions:
 *   PENDING    -> PROCESSING
 *   PROCESSING -> SENT     (successful delivery)
 *   PROCESSING -> PENDING  (retryable delivery failure or stale-processing
 *                          recovery, while attempts remain)
 *   PROCESSING -> FAILED   (permanent failure or attempts exhausted)
 *   SENT       -> (terminal)
 *   FAILED     -> (terminal)
 */
public enum NotificationStatus {
    PENDING,
    PROCESSING,
    SENT,
    FAILED
}
