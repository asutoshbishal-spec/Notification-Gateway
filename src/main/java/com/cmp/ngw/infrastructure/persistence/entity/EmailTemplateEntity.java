
package com.cmp.ngw.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "EMAIL_TEMPLATES")
public class EmailTemplateEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "TEMPLATE_ID", nullable = false, updatable = false)
    private UUID templateId;

    @Column(name = "TEMPLATE_CODE", nullable = false, length = 64)
    private String templateCode;

    @Column(name = "TEMPLATE_NAME", nullable = false, length = 128)
    private String templateName;

    @Column(name = "TEMPLATE_VERSION", nullable = false)
    private int templateVersion;

    @Column(name = "SUBJECT_TEMPLATE", nullable = false, length = 512)
    private String subjectTemplate;

    @Lob
    @Column(name = "BODY_HTML", nullable = false)
    private String bodyHtml;

    @Lob
    @Column(name = "REQUIRED_VARIABLES")
    private String requiredVariables;

    @Column(name = "ACTIVE_STATUS", nullable = false)
    private boolean activeStatus;

    @Column(name = "CREATED_AT", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "UPDATED_AT", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getTemplateId() { return templateId; }
    public void setTemplateId(UUID templateId) { this.templateId = templateId; }
    public String getTemplateCode() { return templateCode; }
    public void setTemplateCode(String templateCode) { this.templateCode = templateCode; }
    public String getTemplateName() { return templateName; }
    public void setTemplateName(String templateName) { this.templateName = templateName; }
    public int getTemplateVersion() { return templateVersion; }
    public void setTemplateVersion(int templateVersion) { this.templateVersion = templateVersion; }
    public String getSubjectTemplate() { return subjectTemplate; }
    public void setSubjectTemplate(String subjectTemplate) { this.subjectTemplate = subjectTemplate; }
    public String getBodyHtml() { return bodyHtml; }
    public void setBodyHtml(String bodyHtml) { this.bodyHtml = bodyHtml; }
    public String getRequiredVariables() { return requiredVariables; }
    public void setRequiredVariables(String requiredVariables) { this.requiredVariables = requiredVariables; }
    public boolean isActiveStatus() { return activeStatus; }
    public void setActiveStatus(boolean activeStatus) { this.activeStatus = activeStatus; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
