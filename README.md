# CMP Notification Gateway (NGW)

A clean, modular, independently deployable **Notification Gateway** for the
CMP platform. CMP business-logic modules invoke NGW over REST to send
centralized **email** notifications.

Supported notification types:

| Type                 | Purpose                        |
|----------------------|--------------------------------|
| `PARTNER_ONBOARDING` | Partner onboarding welcome     |
| `USER_CREATED`       | New CMP user account           |
| `SIM_ACTIVATION`     | SIM activation confirmation    |
| `ORDER_COMPLETED`    | Order completion notice        |
| `PASSWORD_RESET`     | Password reset instructions    |

## Features

- Multiple **To / CC / BCC** recipients
- **Database-managed** email templates with versioning
- `{{placeholder}}` dynamic substitution with **HTML escaping** in bodies
- Mandatory template-variable validation
- **Idempotency** via `Idempotency-Key` + `X-Client-Id` headers
- Notification history, status tracking, attempt history
- Retry with **exponential backoff** (configurable)
- **Transport-decoupled** design: REST dispatcher today, Kafka dispatcher
  can be added later against the same `NotificationService`
- SMTP behind an `EmailProvider` port; **no fake delivery** — a
  notification is only `SENT` when the SMTP server accepts the message
- Structured logging with **correlation IDs** (`X-Request-Id`)
- Swagger/OpenAPI documentation, health endpoint

## Architecture

```
REST API ──> NotificationDispatcher (port)
                 │  RestNotificationDispatcher   (today)
                 │  KafkaNotificationDispatcher  (future)
                 v
           NotificationService ──> TemplateService / TemplateRenderer
                 │                          │
                 v                          v
        NotificationRepository        EmailTemplateRepository
                 │
        NotificationDeliveryService ──> EmailProvider (port)
                                              │
                                        SmtpEmailProvider ──> SMTP
```

- `api` — controllers, DTOs, exception handling (thin)
- `application` — services, dispatcher contract, ports
- `domain` — enums, exceptions, transport-agnostic models
- `infrastructure` — JPA entities/repositories, SMTP provider, config
- `worker` — scheduled delivery worker

## Technology stack

Java 21 · Spring Boot 4.1.2 · Maven · Spring Data JPA · Hibernate ·
Flyway · H2 (local) · Spring MVC · Jakarta Validation · Spring Mail ·
Actuator · springdoc-openapi · JUnit 5 / Mockito

## Project status / pending items

- **SMTP settings are NOT yet provided** by the CMP module owner.
  All `NGW_SMTP_*` values are externalized; the delivery worker and the
  connectivity probe are **disabled by default**. Until SMTP is
  configured, accepted notifications remain `PENDING`.
- **Production database is NOT confirmed.** The Flyway/H2 schema is for
  local development only and is not the approved production schema.
- **Service-to-service auth** between CMP modules and NGW is pending the
  CMP security standard.

## Build & run

Prerequisites: JDK 21, Maven 3.9+.

```bash
mvn clean verify          # build + tests
mvn spring-boot:run       # run with the local profile (default)
```

### Local endpoints

| Endpoint | Description |
|---|---|
| `http://localhost:8080/api/v1/notifications/email` | Submit email notification (POST) |
| `http://localhost:8080/api/v1/notifications/{id}` | Notification status (GET) |
| `http://localhost:8080/api/v1/notifications?referenceId=...` | List by reference (GET) |
| `http://localhost:8080/actuator/health` | Health |
| `http://localhost:8080/swagger-ui.html` | Swagger UI |
| `http://localhost:8080/h2-console` | H2 console (local only) |

### Configuration

See `.env.example` for all `NGW_*` variables. Profiles:
`application.yml` (base) → `application-local.yml` (default; H2, SMTP
and worker disabled) → `application-prod.yml` (external DB/SMTP via env).

To enable delivery locally once SMTP is provided:

```bash
set NGW_SMTP_HOST=smtp.example.com
set NGW_SMTP_USERNAME=...
set NGW_SMTP_PASSWORD=...
set NGW_SMTP_AUTH=true
set NGW_SMTP_STARTTLS=true
set NGW_WORKER_ENABLED=true
set NGW_SMTP_CONNECTIVITY_CHECK=true
mvn spring-boot:run
```

## API examples

### Submit notification — `POST /api/v1/notifications/email`

Headers: `Idempotency-Key: <unique>`, `X-Client-Id: <calling-module>` (optional)

```json
{
  "notificationType": "PARTNER_ONBOARDING",
  "recipients": {
    "to": ["admin@example.com", "partner@example.com"],
    "cc": ["support@example.com"],
    "bcc": []
  },
  "templateData": {
    "partnerName": "ABC Telecom",
    "contactName": "John",
    "partnerId": "PARTNER001"
  },
  "referenceId": "PARTNER001"
}
```

`202 Accepted`:

```json
{
  "notificationId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "notificationType": "PARTNER_ONBOARDING",
  "referenceId": "PARTNER001",
  "status": "PENDING",
  "message": "Notification accepted for processing"
}
```

### Errors

| Status | Meaning |
|---|---|
| 400 | Bean validation / business validation failure |
| 404 | Unknown notification ID, or no active template for the type |
| 422 | Missing mandatory template variables (`details` lists them) |
| 500 | Unexpected error |

See `postman/NGW.postman_collection.json` for an importable collection
covering success, invalid email, missing variables and lookups.

## Status lifecycle

`PENDING → PROCESSING → SENT | FAILED`

- Worker claims rows atomically (`PENDING → PROCESSING` guarded update),
  so multiple instances cannot process the same notification.
- Retryable SMTP failures requeue as `PENDING` with exponential backoff
  (`ngw.worker.backoff-base-ms` × 2^n, capped at `backoff-max-ms`).
- After `ngw.worker.max-attempts` the notification becomes `FAILED`
  permanently with a sanitized `failure_reason`.
- Every attempt is recorded in `notification_attempts`.

## Security notes

- No credentials, tokens or request bodies are logged.
- BCC addresses are masked in API responses and never logged.
- Template data and rendered HTML are not logged.
- Failure reasons are sanitized (credential-looking content stripped)
  before persistence.
- Do not commit `.env` or database files (see `.gitignore`).

## Future work

- **Kafka dispatcher**: implement `NotificationDispatcher` for Kafka
  consumers; `NotificationService`, `TemplateService`,
  `TemplateRenderer`, `EmailProvider` and repositories are already
  transport-agnostic.
- Additional channels (SMS/push) via new `EmailProvider`-style ports.
- CMP service-to-service authentication once the standard is approved.
- Production database migration scripts once the CMP database is chosen.
