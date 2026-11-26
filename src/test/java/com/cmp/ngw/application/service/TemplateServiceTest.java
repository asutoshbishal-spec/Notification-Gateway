package com.cmp.ngw.application.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cmp.ngw.domain.exception.MissingTemplateVariablesException;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import com.cmp.ngw.infrastructure.persistence.repository.EmailTemplateRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(MockitoExtension.class)
class TemplateServiceTest {

    @Mock
    private EmailTemplateRepository templateRepository;

    private TemplateService service;
    private ListAppender<ILoggingEvent> logAppender;
    private Logger serviceLogger;

    @BeforeEach
    void setUp() {
        service = new TemplateService(
                templateRepository,
                new TemplateRenderer(new ObjectMapper()));
        serviceLogger = (Logger) LoggerFactory.getLogger(TemplateService.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        serviceLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        serviceLogger.detachAppender(logAppender);
    }

    private EmailTemplateEntity template() {
        EmailTemplateEntity t = new EmailTemplateEntity();
        t.setTemplateCode("PARTNER_ONBOARDING");
        t.setSubjectTemplate("Welcome {{partnerName}}");
        t.setBodyHtml("<p>Hello {{contactName}}</p>");
        t.setRequiredVariables("[\"partnerName\",\"contactName\",\"partnerId\"]");
        return t;
    }

    private boolean hasLog(Level level, String messagePart) {
        return logAppender.list.stream()
                .anyMatch(e -> e.getLevel() == level && e.getFormattedMessage().contains(messagePart));
    }

    @Test
    void validateVariablesSucceedsWhenAllMandatoryVariablesProvided() {
        service.validateVariables(template(), Map.of(
                "partnerName", "ABC", "contactName", "John", "partnerId", "P1"));

        assertTrue(hasLog(Level.INFO, "Template variables validated: PARTNER_ONBOARDING"));
        assertFalse(hasLog(Level.WARN, "Template variable validation failed"));
    }

    @Test
    void validateVariablesThrowsAndWarnsWhenMandatoryVariablesMissing() {
        EmailTemplateEntity t = template();
        MissingTemplateVariablesException thrown = assertThrows(
                MissingTemplateVariablesException.class,
                () -> service.validateVariables(t, Map.of("partnerName", "ABC")));

        assertEquals(List.of("contactName", "partnerId"), thrown.getMissingVariables());
        assertTrue(hasLog(Level.WARN,
                "Template variable validation failed for PARTNER_ONBOARDING"));
        assertTrue(hasLog(Level.WARN, "contactName"));
        assertTrue(hasLog(Level.WARN, "partnerId"));
    }

    @Test
    void validateVariablesDoesNotLogSuccessWhenValidationFails() {
        assertThrows(MissingTemplateVariablesException.class,
                () -> service.validateVariables(template(), Map.of()));

        assertFalse(hasLog(Level.INFO, "Template variables validated"));
    }
}
