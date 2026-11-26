package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.exception.MissingTemplateVariablesException;
import com.cmp.ngw.domain.exception.TemplateConfigurationException;
import com.cmp.ngw.domain.model.RenderedEmail;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemplateRendererTest {

    private TemplateRenderer renderer;

    @BeforeEach
    void setUp() {
       renderer = new TemplateRenderer(new ObjectMapper());
    }

    private EmailTemplateEntity template(String requiredJson) {
        EmailTemplateEntity t = new EmailTemplateEntity();
        t.setTemplateCode("PARTNER_ONBOARDING");
        t.setSubjectTemplate("Welcome to CMP - {{partnerName}}");
        t.setBodyHtml("<p>Hello {{contactName}}, partner {{partnerName}} id {{partnerId}}</p>");
        t.setRequiredVariables(requiredJson);
        return t;
    }

    @Test
    void substitutesPlaceholdersInSubjectAndBody() {
        RenderedEmail email = renderer.render(template("[\"partnerName\",\"contactName\",\"partnerId\"]"),
                Map.of("partnerName", "ABC Telecom", "contactName", "John", "partnerId", "P001"),
                List.of("a@b.com"), List.of(), List.of());

        assertEquals("Welcome to CMP - ABC Telecom", email.subject());
        assertTrue(email.htmlBody().contains("Hello John"));
        assertTrue(email.htmlBody().contains("partner ABC Telecom id P001"));
    }

    @Test
    void htmlEscapesDynamicValuesInBody() {
        RenderedEmail email = renderer.render(template("[\"partnerName\",\"contactName\",\"partnerId\"]"),
                Map.of("partnerName", "<b>Evil</b>", "contactName", "A&B", "partnerId", "P1"),
                List.of("a@b.com"), List.of(), List.of());

        assertTrue(email.htmlBody().contains("&lt;b&gt;Evil&lt;/b&gt;"));
        assertTrue(email.htmlBody().contains("A&amp;B"));
        // Subject is plain text - not HTML escaped.
        assertEquals("Welcome to CMP - <b>Evil</b>", email.subject());
    }

    @Test
    void throwsWhenMandatoryVariableMissing() {
        MissingTemplateVariablesException ex = assertThrows(MissingTemplateVariablesException.class,
                () -> renderer.render(template("[\"partnerName\",\"partnerId\"]"),
                        Map.of("partnerName", "ABC"),
                        List.of("a@b.com"), List.of(), List.of()));
        assertTrue(ex.getMissingVariables().contains("partnerId"));
    }

    @Test
    void throwsWhenMandatoryVariableBlank() {
        assertThrows(MissingTemplateVariablesException.class,
                () -> renderer.render(template("[\"partnerName\"]"),
                        Map.of("partnerName", "   "),
                        List.of("a@b.com"), List.of(), List.of()));
    }

    @Test
    void optionalPlaceholdersRenderEmpty() {
        RenderedEmail email = renderer.render(template("[]"),
                Map.of(), List.of("a@b.com"), List.of(), List.of());
        assertTrue(email.htmlBody().contains("partner  id"));
    }

    @Test
    void doesNotExecuteTemplateCode() {
        EmailTemplateEntity t = template("[]");
        t.setBodyHtml("{{7*7}} and ${7*7} and <%= 7*7 %>");
        RenderedEmail email = renderer.render(t, Map.of(), List.of("a@b.com"), List.of(), List.of());
        // Non {{name}} expressions are left untouched - no code execution.
        assertTrue(email.htmlBody().contains("{{7*7}}"));
        assertTrue(email.htmlBody().contains("${7*7}"));
        assertTrue(email.htmlBody().contains("<%= 7*7 %>"));
    }

    @Test
    void extractsPlaceholderNames() {
        List<String> names = renderer.extractPlaceholders("Hi {{ userName }} id {{userId}}");
        assertEquals(List.of("userName", "userId"), names);
    }

    @Test
    void allowsNullRequiredVariablesConfiguration() {
        assertEquals(List.of(), renderer.parseRequiredVariables(null));
    }

    @Test
    void rejectsBlankRequiredVariablesConfiguration() {
        assertThrows(TemplateConfigurationException.class,
                () -> renderer.parseRequiredVariables(" "));
    }

    @Test
    void rejectsMalformedRequiredVariablesJson() {
        assertThrows(TemplateConfigurationException.class,
                () -> renderer.parseRequiredVariables("[\"partnerName\","));
    }

    @Test
    void rejectsNonArrayRequiredVariablesJson() {
        assertThrows(TemplateConfigurationException.class,
                () -> renderer.parseRequiredVariables("{\"required\":\"partnerName\"}"));
    }

    @Test
    void rejectsNonStringRequiredVariableEntries() {
        assertThrows(TemplateConfigurationException.class,
                () -> renderer.parseRequiredVariables("[\"partnerName\",123]"));
    }

    @Test
    void rejectsBlankRequiredVariableNames() {
        assertThrows(TemplateConfigurationException.class,
                () -> renderer.parseRequiredVariables("[\"partnerName\", \" \"]"));
    }
}
