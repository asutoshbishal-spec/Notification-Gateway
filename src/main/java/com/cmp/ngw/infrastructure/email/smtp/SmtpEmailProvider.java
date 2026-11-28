package com.cmp.ngw.infrastructure.email.smtp;

import com.cmp.ngw.application.port.EmailProvider;
import com.cmp.ngw.domain.exception.EmailDeliveryException;
import com.cmp.ngw.domain.model.RenderedEmail;
import com.cmp.ngw.infrastructure.configuration.NgwProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;

/**
 * SMTP implementation of {@link EmailProvider} backed by Spring's
 * JavaMailSender. Connection settings (host, port, auth, STARTTLS,
 * timeouts) are configured via spring.mail.* properties bound from
 * NGW_SMTP_* environment variables. The sender address is configured
 * via ngw.smtp.from bound from NGW_SMTP_FROM.
 *
 * This provider never fakes success: a notification is only considered
 * delivered when the SMTP server accepts the message.
 */
@Component
public class SmtpEmailProvider implements EmailProvider {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailProvider.class);

    private final JavaMailSenderImpl mailSender;
    private final NgwProperties properties;

    public SmtpEmailProvider(JavaMailSenderImpl mailSender, NgwProperties properties) {
        this.mailSender = mailSender;
        this.properties = properties;
    }

    @Override
    public boolean isConfigured() {
        boolean hasHost = StringUtils.hasText(mailSender.getHost());
        boolean hasFrom = StringUtils.hasText(properties.getSmtp().getFrom());
        boolean authEnabled = "true".equalsIgnoreCase(mailSender.getJavaMailProperties()
                .getProperty("mail.smtp.auth"));
        boolean hasAuth = !authEnabled ||
                (StringUtils.hasText(mailSender.getUsername()) &&
                 StringUtils.hasText(mailSender.getPassword()));
        return hasHost && hasFrom && hasAuth;
    }

    @Override
    public void send(RenderedEmail email) {
        if (!isConfigured()) {
            throw new EmailDeliveryException(
                    "SMTP is not configured; cannot deliver notification");
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true,
                    StandardCharsets.UTF_8.name());
            helper.setFrom(properties.getSmtp().getFrom());
            helper.setSubject(email.subject());
            helper.setText(email.htmlBody(), true);
            helper.setTo(email.to().toArray(String[]::new));
            if (!email.cc().isEmpty()) {
                helper.setCc(email.cc().toArray(String[]::new));
            }
            if (!email.bcc().isEmpty()) {
                helper.setBcc(email.bcc().toArray(String[]::new));
            }
            mailSender.send(message);
            log.info("Email accepted by SMTP server. Recipients TO={}, CC={}, BCC={}",
                    email.to().size(), email.cc().size(), email.bcc().size());
        } catch (MessagingException | MailException e) {
            // Sanitize: mail exceptions can embed server responses; strip
            // anything resembling credentials before propagating.
            String safe = sanitize(e.getMessage());
            log.warn("SMTP delivery failed: {}", safe);
            throw new EmailDeliveryException("SMTP delivery failed: " + safe, e);
        }
    }

    @Override
    public boolean connectivityCheck() {
        if (!isConfigured()) {
            log.info("SMTP connectivity check skipped: "
                    + "SMTP configuration is not available.");
            return false;
        }
        try {
            mailSender.testConnection();
            log.info("SMTP connectivity check succeeded for host {}:{}",
                    mailSender.getHost(), mailSender.getPort());
            return true;
        } catch (MailException | MessagingException e) {
            log.warn("SMTP connectivity check failed: {}", sanitize(e.getMessage()));
            return false;
        }
    }

    private String sanitize(String message) {
        if (message == null) {
            return "unknown error";
        }
        return message
                .replaceAll("(?i)(password|passwd|secret|token|api[-_]?key)\\s*[=:]\\s*\\S+", "$1=***")
                .replaceAll("(?i)bearer\\s+\\S+", "Bearer ***");
    }
}
