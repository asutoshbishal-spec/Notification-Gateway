package com.cmp.ngw.application.dispatcher;

import com.cmp.ngw.domain.model.EmailNotificationRequest;
import com.cmp.ngw.domain.model.NotificationResult;

/**
 * Common notification-dispatching contract.
 *
 * Implementations:
 *   - RestNotificationDispatcher  (invoked by the REST controller)
 *   - KafkaNotificationDispatcher (future; will invoke the same
 *     NotificationService, keeping processing decoupled from transport)
 */
public interface NotificationDispatcher {

    NotificationResult dispatch(EmailNotificationRequest request);
}
