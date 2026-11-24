package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.exception.MissingTemplateVariablesException;
import com.cmp.ngw.domain.exception.NotificationValidationException;
import com.cmp.ngw.domain.model.RenderedEmail;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders DB-managed email templates.
 *
 * Templates only support simple {{placeholder}} substitution - there is
 * deliberately no expression language, script execution or template
 * inheritance, so template content cannot execute arbitrary code.
 * Dynamic values are HTML-escaped before being placed into the HTML body.
 */
@Component
public class TemplateRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.-]+)\\s*}}");

    /**
     * Validates that all mandatory placeholders have non-blank values and
     * returns the rendered subject + HTML body.
     */
    public RenderedEmail render(EmailTemplateEntity template, Map<String, String> templateData,
                                List<String> to, List<String> cc, List<String> bcc) {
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

        return new RenderedEmail(subject, body,
                List.copyOf(to), List.copyOf(cc), List.copyOf(bcc));
    }

    /** All placeholder names referenced anywhere in the template. */
    public List<String> extractPlaceholders(String templateText) {
        List<String> names = new ArrayList<>();
        if (templateText == null) {
            return names;
        }
        Matcher m = PLACEHOLDER.matcher(templateText);
        while (m.find()) {
            names.add(m.group(1));
        }
        return names;
    }

    private String substitute(String templateText, Map<String, String> data, boolean htmlEscape) {
        if (templateText == null) {
            return "";
        }
        Matcher m = PLACEHOLDER.matcher(templateText);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String value = data.getOrDefault(name, "");
            // Optional placeholders render empty when not supplied.
            m.appendReplacement(out, Matcher.quoteReplacement(
                    htmlEscape ? HtmlUtils.htmlEscape(value) : value));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** Parses the required_variables JSON array; returns empty list on null/blank/invalid. */
    @SuppressWarnings("unchecked")
    List<String> parseRequiredVariables(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            // Minimal JSON array parsing without pulling in a mapper here.
            String trimmed = json.trim();
            if (!trimmed.startsWith("[") || !trimmed.endsWith("]")) {
                return List.of();
            }
            String inner = trimmed.substring(1, trimmed.length() - 1).trim();
            if (inner.isEmpty()) {
                return List.of();
            }
            List<String> result = new ArrayList<>();
            for (String part : inner.split(",")) {
                String name = part.trim();
                if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
                    name = name.substring(1, name.length() - 1);
                }
                if (!name.isEmpty()) {
                    result.add(name);
                }
            }
            return result;
        } catch (RuntimeException e) {
            throw new NotificationValidationException(
                    "Invalid required_variables configuration on template: " + e.getMessage());
        }
    }
}
