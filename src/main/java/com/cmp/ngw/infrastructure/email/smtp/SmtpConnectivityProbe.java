package com.cmp.ngw.infrastructure.email.smtp;

import com.cmp.ngw.application.port.EmailProvider;
import com.cmp.ngw.infrastructure.configuration.NgwProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Runs an SMTP connectivity probe at startup when explicitly enabled
 * (ngw.smtp.connectivity-check.enabled=true) AND SMTP settings are
 * present. When settings are absent it logs that the check was skipped -
 * it never attempts a connection with fake credentials.
 */
@Component
public class SmtpConnectivityProbe implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SmtpConnectivityProbe.class);

    private final EmailProvider emailProvider;
    private final NgwProperties properties;

    public SmtpConnectivityProbe(EmailProvider emailProvider, NgwProperties properties) {
        this.emailProvider = emailProvider;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.getSmtp().getConnectivityCheck().isEnabled()) {
            if (!emailProvider.isConfigured()) {
                log.info("SMTP configuration unavailable. "
                        + "Email delivery is disabled until NGW_SMTP_* settings are provided.");
            } else {
                log.info("SMTP connectivity check disabled "
                        + "(ngw.smtp.connectivity-check.enabled=false).");
            }
            return;
        }
        if (!emailProvider.isConfigured()) {
            log.info("SMTP connectivity check skipped: "
                    + "SMTP configuration is not available.");
            return;
        }
        boolean ok = emailProvider.connectivityCheck();
        if (!ok) {
            log.warn("SMTP connectivity check failed. Notifications will remain PENDING "
                    + "until SMTP is reachable.");
        }
    }
}
