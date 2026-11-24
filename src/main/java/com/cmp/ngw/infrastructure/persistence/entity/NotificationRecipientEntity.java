
package com.cmp.ngw.infrastructure.persistence.entity;

import com.cmp.ngw.domain.enums.RecipientType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "NOTIFICATION_RECIPIENTS")
public class NotificationRecipientEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "RECIPIENT_ID", nullable = false, updatable = false)
    private UUID recipientId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "NOTIFICATION_ID", nullable = false)
    private NotificationEntity notification;

    @Enumerated(EnumType.STRING)
    @Column(name = "RECIPIENT_TYPE", nullable = false, length = 8)
    private RecipientType recipientType;

    @Column(name = "EMAIL_ADDRESS", nullable = false, length = 320)
    private String emailAddress;

    public UUID getRecipientId() { return recipientId; }
    public NotificationEntity getNotification() { return notification; }
    public void setNotification(NotificationEntity notification) { this.notification = notification; }
    public RecipientType getRecipientType() { return recipientType; }
    public void setRecipientType(RecipientType recipientType) { this.recipientType = recipientType; }
    public String getEmailAddress() { return emailAddress; }
    public void setEmailAddress(String emailAddress) { this.emailAddress = emailAddress; }
}
