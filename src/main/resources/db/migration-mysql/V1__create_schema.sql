
-- NGW MySQL schema for local development.
-- This is NOT an approved CMP production schema.

CREATE TABLE email_templates (
    template_id        BINARY(16)   NOT NULL PRIMARY KEY,
    template_code      VARCHAR(64)  NOT NULL,
    template_name      VARCHAR(128) NOT NULL,
    template_version   INT          NOT NULL,
    subject_template   VARCHAR(512) NOT NULL,
    body_html          LONGTEXT     NOT NULL,
    required_variables LONGTEXT,
    active_status      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at         TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at         TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX idx_email_templates_code_active
    ON email_templates (template_code, active_status);


CREATE TABLE notifications (
    notification_id     BINARY(16)   NOT NULL PRIMARY KEY,
    notification_type   VARCHAR(32)  NOT NULL,
    template_id         BINARY(16)   NOT NULL,
    reference_id        VARCHAR(128),
    client_id           VARCHAR(64)  NOT NULL,
    idempotency_key     VARCHAR(128) NOT NULL,
    template_data       LONGTEXT,
    status              VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    attempt_count       INT          NOT NULL DEFAULT 0,
    request_timestamp   TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    sent_timestamp      TIMESTAMP(6),
    next_attempt_at     TIMESTAMP(6),
    failure_reason      VARCHAR(1024),

    CONSTRAINT fk_notifications_template
        FOREIGN KEY (template_id)
        REFERENCES email_templates (template_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE UNIQUE INDEX uq_notifications_client_idempotency
    ON notifications (client_id, idempotency_key);

CREATE INDEX idx_notifications_status_next_attempt
    ON notifications (status, next_attempt_at);

CREATE INDEX idx_notifications_reference_id
    ON notifications (reference_id);


CREATE TABLE notification_recipients (
    recipient_id      BINARY(16)   NOT NULL PRIMARY KEY,
    notification_id   BINARY(16)   NOT NULL,
    recipient_type    VARCHAR(8)   NOT NULL,
    email_address     VARCHAR(320) NOT NULL,

    CONSTRAINT fk_recipients_notification
        FOREIGN KEY (notification_id)
        REFERENCES notifications (notification_id)
        ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX idx_recipients_notification
    ON notification_recipients (notification_id);


CREATE TABLE notification_attempts (
    attempt_id        BINARY(16)   NOT NULL PRIMARY KEY,
    notification_id   BINARY(16)   NOT NULL,
    attempt_number    INT          NOT NULL,
    attempt_status    VARCHAR(24)  NOT NULL,
    error_code        VARCHAR(64),
    error_message     VARCHAR(1024),
    attempted_at      TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    CONSTRAINT fk_attempts_notification
        FOREIGN KEY (notification_id)
        REFERENCES notifications (notification_id)
        ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX idx_attempts_notification
    ON notification_attempts (notification_id);
