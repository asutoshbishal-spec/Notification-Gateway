
package com.cmp.ngw.infrastructure.persistence.entity;

import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.domain.enums.NotificationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "NOTIFICATIONS")
public class NotificationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "NOTIFICATION_ID", nullable = false, updatable = false)
    private UUID notificationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "NOTIFICATION_TYPE", nullable = false, length = 32)
    private NotificationType notificationType;

    /**
     * Pinned template version: existing notifications always render with
     * the template version captured at submission time.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "TEMPLATE_ID", nullable = false)
    private EmailTemplateEntity template;

    @Column(name = "REFERENCE_ID", length = 128)
    private String referenceId;

    @Column(name = "CLIENT_ID", nullable = false, length = 64)
    private String clientId;

    @Column(name = "IDEMPOTENCY_KEY", nullable = false, length = 128)
    private String idempotencyKey;

    @Lob
    @Column(name = "TEMPLATE_DATA")
    private String templateData;

    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, length = 16)
    private NotificationStatus status = NotificationStatus.PENDING;

    @Column(name = "ATTEMPT_COUNT", nullable = false)
    private int attemptCount;

    @Column(name = "REQUEST_TIMESTAMP", nullable = false)
    private Instant requestTimestamp = Instant.now();

    @Column(name = "SENT_TIMESTAMP")
    private Instant sentTimestamp;

    @Column(name = "NEXT_ATTEMPT_AT")
    private Instant nextAttemptAt;

    @Column(name = "FAILURE_REASON", length = 1024)
    private String failureReason;

    /**
     * Timestamp when the notification entered PROCESSING state.
     * Used for staleness detection and recovery.
     */
    @Column(name = "PROCESSING_STARTED_AT")
    private Instant processingStartedAt;

    /**
     * Fencing token for PROCESSING ownership verification.
     * Fresh UUID for each claim (initial and recovery) prevents
     * concurrent completion from clobbering a reclaimed row.
     */
    @Column(name = "PROCESSING_TOKEN")
    private UUID processingToken;

    public UUID getNotificationId() { return notificationId; }
    public void setNotificationId(UUID notificationId) { this.notificationId = notificationId; }
    public NotificationType getNotificationType() { return notificationType; }
    public void setNotificationType(NotificationType notificationType) { this.notificationType = notificationType; }
    public EmailTemplateEntity getTemplate() { return template; }
    public void setTemplate(EmailTemplateEntity template) { this.template = template; }
    public String getReferenceId() { return referenceId; }
    public void setReferenceId(String referenceId) { this.referenceId = referenceId; }
    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = clientId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getTemplateData() { return templateData; }
    public void setTemplateData(String templateData) { this.templateData = templateData; }
    public NotificationStatus getStatus() { return status; }
    public void setStatus(NotificationStatus status) { this.status = status; }
    public int getAttemptCount() { return attemptCount; }
    public void setAttemptCount(int attemptCount) { this.attemptCount = attemptCount; }
    public Instant getRequestTimestamp() { return requestTimestamp; }
    public void setRequestTimestamp(Instant requestTimestamp) { this.requestTimestamp = requestTimestamp; }
    public Instant getSentTimestamp() { return sentTimestamp; }
    public void setSentTimestamp(Instant sentTimestamp) { this.sentTimestamp = sentTimestamp; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public void setNextAttemptAt(Instant nextAttemptAt) { this.nextAttemptAt = nextAttemptAt; }
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    public Instant getProcessingStartedAt() { return processingStartedAt; }
    public void setProcessingStartedAt(Instant processingStartedAt) { this.processingStartedAt = processingStartedAt; }
    public UUID getProcessingToken() { return processingToken; }
    public void setProcessingToken(UUID processingToken) { this.processingToken = processingToken; }
}
