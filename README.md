# CMP Notification Gateway (NGW)

A clean, modular, independently deployable **Notification Gateway** for the CMP platform. CMP business-logic modules invoke NGW over REST to send centralized **email** notifications.

Supported notification types:

| Type | Purpose |
|---|---|
| `PARTNER_ONBOARDING` | Partner onboarding welcome |
| `USER_CREATED` | New CMP user account |
| `SIM_ACTIVATION` | SIM activation confirmation |
| `ORDER_COMPLETED` | Order completion notice |
| `PASSWORD_RESET` | Password reset instructions |

## Features

- Multiple **TO / CC / BCC** recipients
- **Database-managed** email templates with versioning
- `{{placeholder}}` dynamic substitution with **HTML escaping** in email bodies
- Mandatory template-variable validation
- **Idempotency** via `Idempotency-Key` and `X-Client-Id` headers
- Notification history, status tracking and attempt history
- Retry with configurable **exponential backoff**
- **Transport-decoupled** design using the `NotificationDispatcher` abstraction; REST dispatcher implemented, Kafka dispatcher planned
- SMTP behind an `EmailProvider` port; no fake delivery - a notification is marked `SENT` only after the SMTP server accepts the message
- Asynchronous database-backed delivery worker
- Stale `PROCESSING` notification recovery
- Correlation ID support (`X-Request-Id`)
- Swagger/OpenAPI documentation and health endpoint

## Architecture

```text
REST API
   |
   v
NotificationDispatcher (interface)
   |
   v
RestNotificationDispatcher
   |
   v
Notification Application Services
   |
   +------> TemplateService / TemplateRenderer
   |
   +------> Notification Repository
   |
   v
Notification Worker
   |
   v
NotificationDeliveryService
   |
   v
EmailProvider (interface)
   |
   v
SmtpEmailProvider
   |
   v
SMTP Server
```

- `api` - controllers, DTOs, validation and exception handling
- `application` - notification services, dispatcher contract and provider ports
- `domain` - enums, exceptions and domain models
- `infrastructure` - JPA entities, repositories, SMTP provider and configuration
- `worker` - scheduled delivery worker and stale-processing recovery

The current dispatcher implementation is REST-based. Kafka integration is not implemented.

## Technology stack

Java 21  |  Spring Boot 4.2.0  |  Maven  |  Spring Web  |  Spring Data JPA  |  Hibernate  |  Flyway  |  H2  |  MySQL 8.4  |  Spring Validation  |  Spring Mail  |  Actuator  |  springdoc-openapi  |  JUnit 5  |  Mockito

## Project status / pending items

- **SMTP configuration and real delivery verification are pending.** The SMTP provider implementation and automated tests are complete, but the approved company SMTP settings have not yet been provided by the CMP module owner. The delivery worker and connectivity probe are disabled by default. Until SMTP is configured and delivery processing is safely enabled, accepted notifications remain `PENDING`.
- **Production database is NOT confirmed.** H2 is used for local development and automated tests. MySQL integration testing is available, but the production database and deployment configuration still require approval.
- **Service-to-service authentication and authorization** between CMP modules and NGW are pending the CMP security standard.
- **API authentication is not implemented.** The bearer authentication declaration in OpenAPI is documentation metadata only; it does not protect the actual endpoints.
- **OAuth 2.0 SMTP authentication is not implemented.** The current provider supports SMTP username/password authentication or unauthenticated SMTP, depending on configuration.

## Build & run

Prerequisites: JDK 21, Maven 3.9+.

```bash
mvn clean verify
mvn spring-boot:run
```

The default profile is `local`, which uses an in-memory H2 database.

### Run with MySQL profile

Configure a local MySQL database and provide its credentials through environment variables.

The local MySQL profile uses:
- Port: `3307`
- Database: `notification_gateway`

PowerShell:

```powershell
$env:NGW_DB_USERNAME = "your_database_username"
$env:NGW_DB_PASSWORD = "your_database_password"

mvn spring-boot:run "-Dspring-boot.run.profiles=mysql"
```

Do not commit database credentials or other secrets.

### Local endpoints

| Endpoint | Description |
|---|---|
| `http://localhost:8080/api/v1/notifications/email` | Submit email notification (POST) |
| `http://localhost:8080/api/v1/notifications/{notificationId}` | Notification status (GET) |
| `http://localhost:8080/api/v1/notifications?referenceId=...` | List by reference ID (GET) |
| `http://localhost:8080/actuator/health` | Health |
| `http://localhost:8080/swagger-ui.html` | Swagger UI |
| `http://localhost:8080/v3/api-docs` | OpenAPI specification |
| `http://localhost:8080/h2-console` | H2 console (local only) |

## Configuration

See `.env.example` for the available `NGW_*` configuration variables.

Profiles:

| Profile | Purpose |
|---|---|
| `local` | Default local development profile using H2 |
| `mysql` | Local MySQL development |
| `prod` | External database and SMTP configuration |
| `ci-mysql` | MySQL integration testing in CI |

`application.yml` contains common configuration. Profile-specific settings are maintained in the corresponding `application-*.yml` files.

The `.env.example` file documents configuration names and defaults. Spring Boot does not automatically load a `.env` file unless an additional loader is configured. Provide environment variables through your shell, IDE, deployment environment or approved secret-management mechanism.

### Database configuration

Database settings are externalized through:

- `NGW_DB_URL`
- `NGW_DB_USERNAME`
- `NGW_DB_PASSWORD`
- `NGW_DB_DRIVER`

Flyway manages database migrations. Migration locations by profile:

- Local profile: `classpath:db/migration` (H2)
- MySQL and CI MySQL profiles: `classpath:db/migration-mysql`
- Production currently enables Flyway without an explicit location, so Flyway uses its default `classpath:db/migration`

The module owner has confirmed that production uses MySQL. Production configuration must use the MySQL migration set (`classpath:db/migration-mysql`). The exact production MySQL version and deployment configuration still need verification before deployment.

Production database vendor (MySQL) is confirmed. The exact production MySQL version, connection details, and deployment configuration are still pending verification.

### SMTP configuration

SMTP settings are externalized through the `NGW_SMTP_*` variables.

Relevant settings include:

- `NGW_SMTP_HOST`
- `NGW_SMTP_PORT`
- `NGW_SMTP_USERNAME`
- `NGW_SMTP_PASSWORD`
- `NGW_SMTP_AUTH`
- `NGW_SMTP_STARTTLS`
- `NGW_SMTP_SSL`
- `NGW_SMTP_CONNECT_TIMEOUT`
- `NGW_SMTP_READ_TIMEOUT`
- `NGW_SMTP_WRITE_TIMEOUT`
- `NGW_SMTP_FROM`

The sender address is configured through `NGW_SMTP_FROM`.

The actual SMTP hostname, port, TLS requirements, authentication method and approved sender must be confirmed by the module owner or administrator. Do not assume a generic Gmail SMTP configuration is authorized for company use.

Never commit SMTP credentials or store secrets in source control. Use the organization's approved secret-management process.

### Worker and connectivity configuration

The delivery worker and SMTP connectivity check are disabled by default.

Important settings:

| Variable | Default |
|---|---:|
| `NGW_WORKER_ENABLED` | `false` |
| `NGW_WORKER_FIXED_DELAY_MS` | `15000` |
| `NGW_WORKER_BATCH_SIZE` | `10` |
| `NGW_MAX_ATTEMPTS` | `3` |
| `NGW_BACKOFF_BASE_MS` | `2000` |
| `NGW_BACKOFF_MAX_MS` | `300000` |
| `NGW_SMTP_CONNECTIVITY_CHECK` | `false` |

Do not enable the worker against a database containing existing pending notifications until the SMTP configuration and pending queue have been reviewed. Use an isolated test environment for controlled delivery verification.

## API examples

### Submit notification - `POST /api/v1/notifications/email`

Optional headers:

```http
Idempotency-Key: <unique-key>
X-Client-Id: <calling-module>
```

Example request:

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

Example `202 Accepted` response:

```json
{
  "notificationId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "notificationType": "PARTNER_ONBOARDING",
  "referenceId": "PARTNER001",
  "status": "PENDING",
  "message": "Notification accepted for processing"
}
```

`202 Accepted` confirms that NGW accepted the notification for processing. It does not confirm SMTP delivery or recipient inbox delivery.

A duplicate request with the same applicable idempotency key returns the existing notification rather than creating another notification.

### Retrieve notification by ID

```http
GET /api/v1/notifications/{notificationId}
```

### Retrieve notifications by reference ID

```http
GET /api/v1/notifications?referenceId=PARTNER001
```

BCC addresses are masked in notification status API responses.

### Errors

| Status | Meaning |
|---|---|
| `400` | Bean validation, malformed JSON or business validation failure |
| `404` | Unknown notification ID or no active template for the notification type |
| `422` | Missing mandatory template variables; `details` lists missing variables |
| `502` | Email provider failure when surfaced synchronously |
| `500` | Unexpected server error |


See `postman/NGW.postman_collection.json` for an importable collection covering successful requests, invalid email addresses, missing template variables and notification lookups.
## Status lifecycle

```text
PENDING -> PROCESSING -> SENT
                    -> PENDING (retry scheduled)
                    -> FAILED
```

- The worker claims pending rows using a guarded database update to prevent multiple workers from processing the same notification simultaneously.
- Email preparation and provider delivery happen outside the database transaction used for claiming and completing work.
- Completion verifies the processing token to prevent stale workers from overwriting newer processing results.
- Retryable email delivery failures requeue notifications as `PENDING` with exponential backoff.
- Permanent template or rendering failures are not retried.
- After the configured maximum attempts, the notification becomes `FAILED`.
- Every delivery attempt is recorded in `notification_attempts`.
- Stale `PROCESSING` notifications are recovered by the recovery process.

### Retry calculation

```text
backoff = min(baseDelay * 2^(attemptNumber - 1), maximumDelay)
```

Default values:

- Base delay: `2000 ms` (2 seconds)
- Maximum delay: `300000 ms` (5 minutes)
- Maximum attempts: `3`

With these defaults:

- After attempt 1: retry after 2 seconds.
- After attempt 2: retry after 4 seconds.
- After attempt 3: mark the notification `FAILED`.

Recovery of stale processing records increments the attempt count and requeues immediately when attempts remain.

## Security notes

- The controller logs notification type rather than recipient addresses or template data.
- The SMTP provider logs recipient counts rather than individual recipient addresses.
- BCC addresses are masked in API responses.
- Message bodies and template data are not intentionally logged by the normal controller and provider success paths.
- Error messages receive limited credential-pattern sanitization before persistence or provider logging. This is not a guarantee that all sensitive information is removed from every possible log entry.
- Production log access, retention and error-message redaction still require security review.
- API authentication and authorization are not yet implemented.
- Do not commit `.env` files, credentials or database backups containing sensitive information. See `.gitignore`.

## Testing and CI

The project includes automated tests covering API validation, notification persistence, recipient handling, idempotency, dispatcher behavior, SMTP provider behavior and database schema validation.

The latest full Maven verification completed successfully:

- **89 tests**
- **0 failures**
- **0 errors**
- **0 skipped**
- **BUILD SUCCESS**

The regular Maven suite uses H2 and mocks where appropriate. SMTP provider tests verify application behavior but do not prove real SMTP connectivity or real email delivery.

GitHub Actions runs:

- Java 21 Maven build and verification.
- MySQL 8.4 integration/schema validation.

The MySQL integration test runs against an isolated CI MySQL service.

## Future work

- **Real SMTP delivery:** configure the approved company SMTP settings and verify one controlled email delivery.
- **Production database:** confirm the CMP-approved production database and deployment configuration.
- **Service-to-service authentication:** implement authentication and authorization according to the CMP security standard.
- **Kafka dispatcher:** implement a Kafka-based dispatcher if required by the agreed architecture.
- Additional notification channels through suitable provider abstractions.
- OAuth 2.0 SMTP authentication if required by the approved mail platform.
- Production monitoring, deployment and operational hardening.