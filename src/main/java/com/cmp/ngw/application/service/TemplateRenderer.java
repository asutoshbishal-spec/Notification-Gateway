package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.exception.MissingTemplateVariablesException;
import com.cmp.ngw.domain.exception.TemplateConfigurationException;
import com.cmp.ngw.domain.model.RenderedEmail;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders DB-managed email templates.
 *
 * Templates only support simple {{placeholder}} substitution.
 * Dynamic values are HTML-escaped before being placed into the HTML body.
 */
@Component
public class TemplateRenderer {

    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*}}");

    private final ObjectMapper objectMapper;

    public TemplateRenderer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Validates mandatory placeholders and renders the subject and HTML body.
     */
    public RenderedEmail render(EmailTemplateEntity template,
                                Map<String, String> templateData,
                                List<String> to,
                                List<String> cc,
                                List<String> bcc) {

        Map<String, String> data = templateData == null ? Map.of() : templateData;
        List<String> required = parseRequiredVariables(template.getRequiredVariables());

        List<String> missing = required.stream()
                .filter(name -> data.get(name) == null || data.get(name).isBlank())
                .toList();

        if (!missing.isEmpty()) {
            throw new MissingTemplateVariablesException(
                    "Missing mandatory template variables for template '"
                            + template.getTemplateCode() + "': " + missing,
                    missing);
        }

        String subject = substitute(template.getSubjectTemplate(), data, false);
        String body = substitute(template.getBodyHtml(), data, true);

        return new RenderedEmail(
                subject,
                body,
                List.copyOf(to),
                List.copyOf(cc),
                List.copyOf(bcc));
    }

    /**
     * Extracts all placeholder names referenced in template text.
     */
    public List<String> extractPlaceholders(String templateText) {
        List<String> names = new ArrayList<>();

        if (templateText == null) {
            return names;
        }

        Matcher matcher = PLACEHOLDER.matcher(templateText);

        while (matcher.find()) {
            names.add(matcher.group(1));
        }

        return names;
    }

    private String substitute(String templateText,
                              Map<String, String> data,
                              boolean htmlEscape) {

        if (templateText == null) {
            return "";
        }

        Matcher matcher = PLACEHOLDER.matcher(templateText);
        StringBuilder output = new StringBuilder();

        while (matcher.find()) {
            String name = matcher.group(1);
            String value = data.getOrDefault(name, "");

            matcher.appendReplacement(
                    output,
                    Matcher.quoteReplacement(
                            htmlEscape ? HtmlUtils.htmlEscape(value) : value));
        }

        matcher.appendTail(output);
        return output.toString();
    }

    /**
     * Parses mandatory template variables from a JSON array.
     *
     * NULL means no mandatory variables.
     * An empty JSON array is also valid.
     * Invalid configuration must never silently disable validation.
     */
    List<String> parseRequiredVariables(String json) {

        if (json == null) {
            return List.of();
        }

        if (json.isBlank()) {
            throw new TemplateConfigurationException(
                    "Template required_variables cannot be blank");
        }

        JsonNode root;

        try {
            root = objectMapper.readTree(json);
        } catch (Exception e) {
            throw new TemplateConfigurationException(
                    "Template required_variables contains invalid JSON", e);
        }

        if (root == null || !root.isArray()) {
            throw new TemplateConfigurationException(
                    "Template required_variables must be a JSON array");
        }

        List<String> result = new ArrayList<>();

        for (JsonNode node : root) {

            if (!node.isString()) {
                throw new TemplateConfigurationException(
                        "Every required_variables entry must be a string");
            }

            String name = node.asString();

            if (name.isBlank()) {
                throw new TemplateConfigurationException(
                        "Required variable names cannot be blank");
            }

            result.add(name);
        }

        return List.copyOf(result);
    }
}
