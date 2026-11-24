package com.cmp.ngw.application.port;

import com.cmp.ngw.domain.model.RenderedEmail;

/**
 * Port (hexagonal architecture) for outbound email delivery.
 * Implementations: SmtpEmailProvider (SMTP via JavaMailSender).
 */
public interface EmailProvider {

    /**
     * Attempts to deliver the rendered email.
     *
     * @throws com.cmp.ngw.domain.exception.EmailDeliveryException
     *         when the provider rejects or cannot accept the message
     */
    void send(RenderedEmail email);

    /**
     * Reports whether the underlying email transport is configured.
     */
    boolean isConfigured();

    /**
     * Attempts a real connection to the mail server without sending
     * a message. Returns true on success.
     */
    boolean connectivityCheck();
}
