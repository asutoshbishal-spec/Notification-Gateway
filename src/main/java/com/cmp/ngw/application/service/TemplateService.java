package com.cmp.ngw.application.service;

import com.cmp.ngw.domain.enums.NotificationType;
import com.cmp.ngw.domain.exception.MissingTemplateVariablesException;
import com.cmp.ngw.domain.exception.TemplateNotFoundException;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import com.cmp.ngw.infrastructure.persistence.repository.EmailTemplateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Locates and validates database-managed email templates.
 */
@Service
public class TemplateService {

    private static final Logger log = LoggerFactory.getLogger(TemplateService.class);

    private final EmailTemplateRepository templateRepository;
    private final TemplateRenderer templateRenderer;

    public TemplateService(EmailTemplateRepository templateRepository,
                           TemplateRenderer templateRenderer) {
        this.templateRepository = templateRepository;
        this.templateRenderer = templateRenderer;
    }

    /**
     * Finds the latest active template version for a notification type.
     *
     * @throws TemplateNotFoundException when no active template exists
     */
    @Transactional(readOnly = true)
    public EmailTemplateEntity resolveTemplate(NotificationType type) {
        log.info("Template lookup started: {}", type);
        EmailTemplateEntity template = templateRepository
                .findLatestActiveByCode(type.name())
                .orElseThrow(() -> {
                    log.warn("Template missing or inactive: {}", type);
                    return new TemplateNotFoundException(
                            "No active email template found for notification type " + type);
                });
        log.info("Template found: {} (id={}, version={})",
                template.getTemplateCode(), template.getTemplateId(), template.getTemplateVersion());
        return template;
    }

    /**
     * Resolves a previously pinned template by id (used by the worker so a
     * notification keeps rendering with its original template version even
     * after newer versions are published).
     */
    @Transactional(readOnly = true)
    public EmailTemplateEntity findById(UUID templateId) {
        return templateRepository.findById(templateId)
                .orElseThrow(() -> new TemplateNotFoundException(
                        "Pinned template not found: " + templateId));
    }

    /** Validates that all mandatory template variables are supplied. */
    public void validateVariables(EmailTemplateEntity template, java.util.Map<String, String> data) {
        // Rendering performs the actual missing-variable check; invoking the
        // renderer with empty recipient lists is safe because recipients are
        // only copied, not used for validation.
        try {
            templateRenderer.render(template, data, java.util.List.of(), java.util.List.of(), java.util.List.of());
        } catch (MissingTemplateVariablesException e) {
            log.warn("Template variable validation failed for {}: missing variables {}",
                    template.getTemplateCode(), e.getMissingVariables());
            throw e;
        }
        log.info("Template variables validated: {}", template.getTemplateCode());
    }
}
