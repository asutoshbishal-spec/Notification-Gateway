package com.cmp.ngw.application.dispatcher;

import com.cmp.ngw.application.service.NotificationService;
import com.cmp.ngw.domain.model.EmailNotificationRequest;
import com.cmp.ngw.domain.model.NotificationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * REST transport dispatcher. A future KafkaNotificationDispatcher will
 * implement the same {@link NotificationDispatcher} contract and call the
 * same NotificationService - keeping notification processing decoupled
 * from the inbound transport.
 */
@Component("restNotificationDispatcher")
public class RestNotificationDispatcher implements NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(RestNotificationDispatcher.class);

    private final NotificationService notificationService;

    public RestNotificationDispatcher(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Override
    public NotificationResult dispatch(EmailNotificationRequest request) {
        log.info("Dispatching notification via REST dispatcher. Type: {}", request.notificationType());
        NotificationResult result = notificationService.submit(request);
        log.info("Notification accepted. ID: {}, status: {}", result.notificationId(), result.status());
        return result;
    }
}
