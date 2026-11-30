
package com.cmp.ngw.infrastructure.email.smtp;

import com.cmp.ngw.domain.exception.EmailDeliveryException;
import com.cmp.ngw.domain.model.RenderedEmail;
import com.cmp.ngw.infrastructure.configuration.NgwProperties;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SmtpEmailProviderTest {

    private JavaMailSenderImpl mailSender;
    private NgwProperties properties;
    private SmtpEmailProvider provider;
    private Properties mailProperties;

    @BeforeEach
    void setUp() {
        mailSender = mock(JavaMailSenderImpl.class);
        properties = new NgwProperties();

        mailProperties = new Properties();
        mailProperties.setProperty("mail.smtp.auth", "true");

        when(mailSender.getHost()).thenReturn("smtp.gmail.com");
        when(mailSender.getPort()).thenReturn(587);
        when(mailSender.getUsername()).thenReturn("test@gmail.com");
        when(mailSender.getPassword()).thenReturn("test-app-password");
        when(mailSender.getJavaMailProperties()).thenReturn(mailProperties);

        properties.getSmtp().setFrom("test@gmail.com");

        provider = new SmtpEmailProvider(mailSender, properties);
    }

    @Test
    void isConfiguredReturnsTrueWhenAllRequiredSettingsExist() {
        assertTrue(provider.isConfigured());
    }

    @Test
    void isConfiguredReturnsFalseWhenHostIsMissing() {
        when(mailSender.getHost()).thenReturn("");

        assertFalse(provider.isConfigured());
    }

    @Test
    void isConfiguredReturnsFalseWhenSenderAddressIsMissing() {
        properties.getSmtp().setFrom("");

        assertFalse(provider.isConfigured());
    }

    @Test
    void isConfiguredReturnsFalseWhenAuthenticationCredentialsAreMissing() {
        when(mailSender.getPassword()).thenReturn("");

        assertFalse(provider.isConfigured());
    }

    @Test
    void isConfiguredAllowsMissingCredentialsWhenAuthenticationIsDisabled() {
        mailProperties.setProperty("mail.smtp.auth", "false");
        when(mailSender.getUsername()).thenReturn("");
        when(mailSender.getPassword()).thenReturn("");

        assertTrue(provider.isConfigured());
    }

    @Test
    void sendThrowsExceptionWhenSmtpIsNotConfigured() {
        when(mailSender.getHost()).thenReturn("");

        RenderedEmail email = sampleEmail();

        EmailDeliveryException exception = assertThrows(
                EmailDeliveryException.class,
                () -> provider.send(email)
        );

        assertTrue(exception.getMessage().contains("SMTP is not configured"));
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void sendCreatesMessageWithCorrectRecipientsAndContent() throws Exception {
        MimeMessage message = new MimeMessage(
                Session.getInstance(new Properties())
        );

        when(mailSender.createMimeMessage()).thenReturn(message);

        RenderedEmail email = sampleEmail();

        provider.send(email);

        verify(mailSender).send(message);

        assertEquals("NGW SMTP test", message.getSubject());

        assertEquals(
                "test@gmail.com",
                message.getFrom()[0].toString()
        );

        assertEquals(
                2,
                message.getRecipients(Message.RecipientType.TO).length
        );

        assertEquals(
                1,
                message.getRecipients(Message.RecipientType.CC).length
        );

        assertEquals(
                1,
                message.getRecipients(Message.RecipientType.BCC).length
        );
    }

    @Test
    void sendThrowsSanitizedExceptionWhenSmtpDeliveryFails() throws Exception {
        doThrow(new MailSendException("password=secret123"))
                .when(mailSender)
                .send(any(MimeMessage.class));

        when(mailSender.createMimeMessage()).thenReturn(
                new MimeMessage(Session.getInstance(new Properties()))
        );

        EmailDeliveryException exception = assertThrows(
                EmailDeliveryException.class,
                () -> provider.send(sampleEmail())
        );

        assertTrue(exception.getMessage().contains("password=***"));
        assertFalse(exception.getMessage().contains("secret123"));
    }

    @Test
    void connectivityCheckReturnsTrueWhenConnectionSucceeds() throws Exception {
        doNothing().when(mailSender).testConnection();

        assertTrue(provider.connectivityCheck());

        verify(mailSender).testConnection();
    }

    @Test
    void connectivityCheckReturnsFalseWhenConnectionFails() throws Exception {
        doThrow(new MailSendException("Connection refused"))
                .when(mailSender)
                .testConnection();

        assertFalse(provider.connectivityCheck());
    }

    @Test
    void connectivityCheckReturnsFalseWhenSmtpIsNotConfigured() throws Exception {
        when(mailSender.getHost()).thenReturn("");

        assertFalse(provider.connectivityCheck());

        verify(mailSender, never()).testConnection();
    }

    private RenderedEmail sampleEmail() {
        return new RenderedEmail(
                "NGW SMTP test",
                "<html><body><h1>SMTP test</h1></body></html>",
                List.of("recipient1@example.com", "recipient2@example.com"),
                List.of("cc@example.com"),
                List.of("bcc@example.com")
        );
    }
}
