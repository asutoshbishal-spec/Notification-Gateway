-- NGW schema (local H2). NOTE: this is a local-development schema only.
-- The CMP production database has not been confirmed; production schema
-- selection is pending and must be reviewed before deployment.

CREATE TABLE email_templates (
    template_id        UUID         NOT NULL PRIMARY KEY,
    template_code      VARCHAR(64)  NOT NULL,
    template_name      VARCHAR(128) NOT NULL,
    template_version   INT          NOT NULL,
    subject_template   VARCHAR(512) NOT NULL,
    body_html          CLOB         NOT NULL,
    required_variables CLOB,
    active_status      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_email_templates_code_active
    ON email_templates (template_code, active_status);

CREATE TABLE notifications (
    notification_id     UUID         NOT NULL PRIMARY KEY,
    notification_type   VARCHAR(32)  NOT NULL,
    template_id         UUID         NOT NULL,
    reference_id        VARCHAR(128),
    client_id           VARCHAR(64)  NOT NULL,
    idempotency_key     VARCHAR(128) NOT NULL,
    template_data       CLOB,
    status              VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    attempt_count       INT          NOT NULL DEFAULT 0,
    request_timestamp   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_timestamp      TIMESTAMP,
    next_attempt_at     TIMESTAMP,
    failure_reason      VARCHAR(1024),
    CONSTRAINT fk_notifications_template
        FOREIGN KEY (template_id) REFERENCES email_templates (template_id)
);

-- Client-scoped idempotency: the same client may not submit the same
-- idempotency key twice. The service always populates the key (a random
-- UUID is generated when the caller does not supply one).
CREATE UNIQUE INDEX uq_notifications_client_idempotency
    ON notifications (client_id, idempotency_key);

CREATE INDEX idx_notifications_status_next_attempt
    ON notifications (status, next_attempt_at);

CREATE INDEX idx_notifications_reference_id
    ON notifications (reference_id);

CREATE TABLE notification_recipients (
    recipient_id      UUID         NOT NULL PRIMARY KEY,
    notification_id   UUID         NOT NULL,
    recipient_type    VARCHAR(8)   NOT NULL,
    email_address     VARCHAR(320) NOT NULL,
    CONSTRAINT fk_recipients_notification
        FOREIGN KEY (notification_id) REFERENCES notifications (notification_id)
        ON DELETE CASCADE
);

CREATE INDEX idx_recipients_notification
    ON notification_recipients (notification_id);

CREATE TABLE notification_attempts (
    attempt_id        UUID         NOT NULL PRIMARY KEY,
    notification_id   UUID         NOT NULL,
    attempt_number    INT          NOT NULL,
    attempt_status    VARCHAR(24)  NOT NULL,
    error_code        VARCHAR(64),
    error_message     VARCHAR(1024),
    attempted_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_attempts_notification
        FOREIGN KEY (notification_id) REFERENCES notifications (notification_id)
        ON DELETE CASCADE
);

CREATE INDEX idx_attempts_notification
    ON notification_attempts (notification_id);
