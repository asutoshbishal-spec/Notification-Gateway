package com.cmp.ngw.worker;

import com.cmp.ngw.application.service.NotificationDeliveryService;
import com.cmp.ngw.infrastructure.configuration.NgwProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Database-backed delivery worker.
 *
 * Disabled by default (ngw.worker.enabled=false). It must only be enabled
 * once real SMTP settings are configured - until then accepted
 * notifications remain PENDING and no fake delivery is attempted.
 *
 * The fixed delay, batch size, retry count and backoff are all externalized
 * via ngw.worker.* / NGW_* environment variables.
 *
 * Stale PROCESSING recovery runs independently of SMTP availability.
 */
@Component
@ConditionalOnProperty(prefix = "ngw.worker", name = "enabled", havingValue = "true")
public class NotificationWorker {

    private static final Logger log = LoggerFactory.getLogger(NotificationWorker.class);

    private final NotificationDeliveryService deliveryService;
    private final NgwProperties properties;

    public NotificationWorker(NotificationDeliveryService deliveryService,
                              NgwProperties properties) {
        this.deliveryService = deliveryService;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${ngw.worker.fixed-delay-ms}",
            initialDelayString = "${ngw.worker.fixed-delay-ms}")
    public void run() {
        try {
            deliveryService.processPendingBatch();
        } catch (RuntimeException e) {
            // The worker must survive transient DB/SMTP failures.
            log.error("Worker cycle failed: {}", e.toString());
        }
    }

    @Scheduled(fixedDelayString = "${ngw.worker.recovery-delay-ms}",
            initialDelayString = "${ngw.worker.recovery-delay-ms}")
    public void recover() {
        try {
            deliveryService.recoverStaleProcessing();
        } catch (RuntimeException e) {
            log.error("Recovery cycle failed: {}", e.toString());
        }
    }
}
