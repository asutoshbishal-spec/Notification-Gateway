package com.cmp.ngw.application.service;

/**
 * Classification of delivery outcome for completion processing.
 * Determines status transitions and attempt-history semantics.
 */
public enum CompletionKind {
    /** Delivery succeeded. Transition to SENT. */
    SUCCESS,

    /** Transient provider failure. Transition to PENDING with backoff (or FAILED if exhausted). */
    RETRYABLE,

    /** Permanent failure (template missing, render error). Transition to FAILED immediately. */
    PERMANENT,

    /** Recovered from stale PROCESSING state. Transition to PENDING or FAILED based on attempt count. */
    RECOVERED
}
