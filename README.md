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
- 1 MiB JSON request-body limit enforced before controller processing (HTTP 413)
- Swagger/OpenAPI documentation and health endpoint

## Architecture

```mermaid
flowchart TD
    subgraph CMP["CMP platform"]
        MOD["Business modules<br/>(REST clients)"]
    end

    subgraph NGW["Notification Gateway (NGW)"]
        API["REST API<br/>NotificationController"]
        VAL["Request validation<br/>DTO constraints + RequestSizeLimitFilter"]
        DISP["NotificationDispatcher<br/>(REST implementation)"]
        NSVC["NotificationService"]
        TSVC["TemplateService /<br/>TemplateRenderer"]
        DB[("Database<br/>notifications, recipients,<br/>email templates,<br/>notification_attempts")]
        RUN["NotificationWorker.run()<br/>delivery schedule"]
        REC["NotificationWorker.recover()<br/>stale-recovery schedule"]
        DELIV["NotificationDeliveryService<br/>(claim -> send -> complete)"]
        EPORT["EmailProvider port"]
        SMTPAD["SmtpEmailProvider"]
        KAFKA["Kafka dispatcher<br/>(planned - not implemented)"]
    end

    SMTP["SMTP server<br/>(external, config pending)"]

    MOD -->|"POST /api/v1/notifications/email"| API
    API --> VAL
    VAL --> DISP
    DISP --> NSVC
    NSVC --> TSVC
    NSVC -->|"persist PENDING notification<br/>+ recipients"| DB
    TSVC -->|"resolve latest active template"| DB
    RUN -->|"scheduled delivery poll"| DELIV
    REC -->|"scheduled stale recovery"| DELIV
    DELIV <-->|"claim, read and completion updates"| DB
    DELIV --> EPORT
    EPORT --> SMTPAD
    SMTPAD --> SMTP
    KAFKA -.->|"future transport"| NSVC
```

- `api` - controllers, DTOs, validation and exception handling
- `application` - notification services, dispatcher contract and provider ports
- `domain` - enums, exceptions and domain models
- `infrastructure` - JPA entities, repositories, SMTP provider, request-size/correlation filter, connectivity probe and configuration
- `worker` - scheduled delivery worker and stale-processing recovery

The current dispatcher implementation is REST-based. Kafka integration is not implemented; the dashed link shows only the planned future transport and does not imply Kafka is active or required.

## Technology stack

Java 21  |  Spring Boot 4.2.0  |  Maven  |  Spring Web  |  Spring Data JPA  |  Hibernate  |  Flyway  |  H2  |  MySQL 8.4  |  Spring Validation  |  Spring Mail  |  Actuator  |  springdoc-openapi  |  JUnit 5  |  Mockito
## Demo Release

The CMP Notification Gateway development/demo release **`v1.0.0-demo`** has been published on GitHub.

- **GitHub Release:** [CMP Notification Gateway v1.0.0-demo](https://github.com/asutoshbishal-spec/Notification-Gateway/releases/tag/v1.0.0-demo)
- **Technical Project Report:** [Download NGW Technical Project Report (PDF)](https://github.com/asutoshbishal-spec/Notification-Gateway/releases/download/v1.0.0-demo/NGW_Technical_Project_Report_v1.0.0-demo.pdf)
- **PDF SHA-256:** `f2d8afad3e20556b9ee8e22d72d23e8e5e5c5484c88f100c85e7072eb3e4dcd3`

The development/demo implementation and its documented verification are complete. Gmail SMTP connectivity and actual development/demo email receipt have been verified.

**Release status:** Development/demo complete. This release is not production-approved. Production integration remains pending CMP approval and the required security, SMTP, database and deployment configuration.
## Project status / pending items

- **CMP production SMTP configuration and real production delivery verification are pending.** The SMTP provider implementation and automated tests are complete, and development/demo SMTP verification has been performed successfully (see SMTP configuration). The CMP-approved company SMTP settings have not yet been provided by the module owner. Until the approved SMTP settings are configured and delivery processing is safely enabled, accepted notifications remain `PENDING`.
- **Production database is NOT confirmed.** H2 is used for local development and automated tests. MySQL integration testing is available, but the production database and deployment configuration still require approval.
- **Service-to-service authentication and authorization** between CMP modules and NGW are pending the CMP security standard.
- **API authentication is not implemented.** The `bearerAuth` declaration in the OpenAPI specification is provisional documentation metadata only; it does not authenticate or authorize any request and does not protect the actual endpoints. Service-to-service authentication and authorization remain pending the CMP security standard.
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

See `.env.example` for the available `NGW_*` configuration variables. The server port is configurable via `NGW_SERVER_PORT` (default `8080`).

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

Flyway manages database migrations. Two migration sets exist:

- `classpath:db/migration` - H2 schema used by the `local` profile (lowercase table and column names)
- `classpath:db/migration-mysql` - MySQL schema used by the `mysql`, `ci-mysql` and `prod` profiles

The MySQL set contains an additional migration, `V4__uppercase_table_and_column_names.sql`, which renames all business tables and columns to uppercase while preserving data, indexes, primary keys and foreign keys. The H2 and MySQL schemas therefore intentionally differ in naming conventions; this is a known divergence between the local development schema and the MySQL migration set.

Production uses MySQL, and `application-prod.yml` explicitly sets `spring.flyway.locations: classpath:db/migration-mysql`. The exact production MySQL version, connection details, and deployment configuration are still pending verification.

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

SMTP connection settings are bound through `spring.mail.*` from the same `NGW_SMTP_*` variables listed above.

SMTP connectivity and end-to-end delivery have been verified in an isolated development/demo environment using a dedicated Gmail development/demo account against `smtp.gmail.com:587` with STARTTLS. The connectivity check passed, and a real `PARTNER_ONBOARDING` notification submitted via `POST /api/v1/notifications/email` reached status `SENT` (`attemptCount = 1`) with the email received in the Gmail Inbox and the subject and rendered template variables verified. This distinguishes SMTP provider acceptance from recipient inbox confirmation: a `SENT` status plus inbox receipt confirms delivery for this test; the GET status response showed one delivery attempt and no failure reason. The two inbox messages do not establish a retry for this notification. This account and its credentials are for development/demo verification only and are not approved CMP production SMTP settings. No CMP-approved SMTP settings are configured, the delivery worker and connectivity probe are disabled by default, and accepted notifications remain `PENDING` until SMTP is configured and delivery processing is safely enabled.

The actual company SMTP hostname, port, TLS requirements, authentication method and approved sender remain pending CMP approval. Do not assume a generic Gmail SMTP configuration is authorized for company use.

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
| `NGW_STALE_PROCESSING_THRESHOLD_MS` | `300000` |
| `NGW_RECOVERY_DELAY_MS` | `60000` |
| `NGW_SMTP_CONNECTIVITY_CHECK` | `false` |

Do not enable the worker against a database containing existing pending notifications until the SMTP configuration and pending queue have been reviewed. Use an isolated test environment for controlled delivery verification.

## API examples

### Request handling and validation limits

- JSON request bodies are limited to **1 MiB** (1,048,576 bytes). Larger bodies are rejected with `413 Payload Too Large` before controller processing; the limit applies to both `Content-Length` requests and chunked transfer encoding, and only to JSON content types.
- Correlation IDs: an inbound `X-Request-Id` header is honored, or a UUID is generated when absent. The ID is placed in the MDC (`requestId`) for the duration of the request and echoed back on the `X-Request-Id` response header; it is removed from the MDC when the request completes, including rejected requests.
- `templateData`: at most **50 entries**.
- Each recipient list (`to`, `cc`, `bcc`): at most **50 addresses**.
- `referenceId`: at most **128 characters**.
- At least one `TO` recipient is required; CC/BCC-only requests are rejected.

### Submit notification - `POST /api/v1/notifications/email`

Optional headers:

```http
Idempotency-Key: <unique-key>
X-Client-Id: <calling-module>
```

`X-Client-Id` is a caller-supplied value used as a client-scoped idempotency namespace. NGW does not verify that this value represents the actual calling service.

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
| `400` | Bean validation, malformed JSON, request-parameter type mismatch or business validation failure |
| `404` | Unknown notification ID or no active template for the notification type |
| `413` | JSON request body exceeds the 1 MiB limit |
| `422` | Missing mandatory template variables; `details` lists missing variables |
| `502` | Email provider failure when surfaced synchronously |
| `500` | Unexpected server error |


See `postman/NGW.postman_collection.json` for an importable collection covering successful requests, invalid email addresses, missing template variables and notification lookups.
## Status lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING: notification persisted
    PENDING --> PROCESSING: worker claim (guarded update + fencing token)
    PROCESSING --> SENT: provider accepted the email
    PROCESSING --> PENDING: retryable delivery failure, attempts remain (backoff)
    PROCESSING --> FAILED: permanent failure or attempts exhausted
    PROCESSING --> PENDING: stale-processing recovery, attempts remain (immediate requeue)
    PROCESSING --> FAILED: stale-processing recovery, attempts exhausted
    SENT --> [*]
    FAILED --> [*]
```

The two `PROCESSING -> PENDING` transitions have different causes: ordinary delivery retry (scheduled with exponential backoff) versus stale-processing recovery (requeued immediately). `FAILED` and `SENT` are terminal - there is no `FAILED -> PENDING` transition in the implementation.

- The worker claims pending rows using a guarded database update to prevent multiple workers from processing the same notification simultaneously.
- Email preparation and provider delivery happen outside the database transaction used for claiming and completing work.
- Completion verifies the processing token to prevent stale workers from overwriting newer processing results.
- Retryable email delivery failures requeue notifications as `PENDING` with exponential backoff.
- Permanent template or rendering failures are not retried.
- After the configured maximum attempts, the notification becomes `FAILED`.
- Every delivery attempt is recorded in `notification_attempts`.
- Stale `PROCESSING` notifications are recovered by a separate scheduled recovery process; this is distinct from ordinary delivery retry.

### Delivery pipeline

The delivery worker is disabled by default (`ngw.worker.enabled=false`) and must be enabled explicitly per environment. `NotificationWorker` runs two independent schedules:

- `run()` - every `ngw.worker.fixed-delay-ms` (default `15000` ms), claims and delivers a batch of due `PENDING` notifications (`ngw.worker.batch-size`, default `10`).
- `recover()` - every `ngw.worker.recovery-delay-ms` (default `60000` ms), reclaims `PROCESSING` notifications whose `processing_started_at` is older than `ngw.worker.stale-processing-threshold-ms` (default `300000` ms).

Each delivery runs in three phases:

1. **Claim** - `NotificationClaimService.claim()` atomically transitions `PENDING -> PROCESSING` in its own transaction (`REQUIRES_NEW`), stamps `processing_started_at` and writes a fresh `processing_token` fencing token (added by migration `V3`). The guarded update ensures only one worker can claim a notification.
2. **Prepare and send** - template rendering and `EmailProvider.send()` run outside any database transaction. The notification's pinned `template_id` is used, so it keeps rendering with the template version resolved at submission time even after newer template versions are published.
3. **Complete** - `NotificationCompletionService.complete()` re-reads the row under a pessimistic write lock, verifies the fencing token still matches and the row is still `PROCESSING`, increments `attempt_count` exactly once, records a `notification_attempts` row and applies the status transition. If the fence was lost (for example, the row was reclaimed by recovery), the stale completion is discarded.

Template selection: at submission time `TemplateService.resolveTemplate()` picks the latest active template version for the notification type; the resolved `template_id` is stored on the notification and reused at delivery time.

### Delivery sequence

```mermaid
sequenceDiagram
    autonumber
    participant CMP as CMP business module
    participant API as REST API (NotificationController)
    participant DSP as NotificationDispatcher (REST)
    participant SVC as NotificationService / TemplateService
    participant DB as Database
    participant W as NotificationWorker.run()
    participant D as NotificationDeliveryService
    participant P as EmailProvider / SmtpEmailProvider
    participant SMTP as SMTP server

    CMP->>API: POST /api/v1/notifications/email
    API->>API: validate request (DTO constraints, 1 MiB body limit)
    API->>DSP: dispatch(request)
    DSP->>SVC: submit(request)
    SVC->>SVC: resolveTemplate() - latest active version, validateVariables()
    SVC->>DB: persist notification (PENDING, pinned template_id) + recipients
    API-->>CMP: 202 Accepted (notificationId, status PENDING)

    Note over W,SMTP: Delivery worker cycle (every ngw.worker.fixed-delay-ms)
    W->>D: processPendingBatch()
    D->>DB: findDuePending(now, batchSize)
    loop each due notification
        D->>DB: claim(): guarded UPDATE PENDING -> PROCESSING<br/>stamps processing_started_at + processing_token
        alt claim lost (already claimed)
            DB-->>D: 0 rows updated - skip
        else claimed
            D->>DB: load notification + recipients (no transaction held)
            D->>D: render pinned template
            D->>P: send(email)
            alt send accepted
                P->>SMTP: deliver message
                SMTP-->>P: accepted
                D->>DB: complete(SUCCESS): lock row, verify token,<br/>attempt_count + 1, record attempt, status SENT
            else retryable provider failure
                D->>DB: complete(RETRYABLE): status PENDING,<br/>next_attempt_at = now + backoff<br/>(FAILED when attempts exhausted)
            else permanent failure
                D->>DB: complete(PERMANENT): status FAILED,<br/>record attempt
            end
        end
    end
```

```mermaid
sequenceDiagram
    autonumber
    participant W as NotificationWorker.recover()
    participant D as NotificationDeliveryService
    participant DB as Database

    Note over W,DB: Stale-processing recovery (every ngw.worker.recovery-delay-ms)
    W->>D: recoverStaleProcessing()
    D->>DB: findStaleProcessing(cutoff, batchSize)<br/>PROCESSING rows older than stale-processing-threshold-ms
    loop each stale notification
        D->>DB: claimForRecovery(): guarded UPDATE on PROCESSING rows<br/>older than cutoff - refreshes token, status stays PROCESSING
        alt recovery claim lost
            DB-->>D: 0 rows updated - skip
        else reclaimed
            D->>DB: complete(RECOVERED): lock row, verify token,<br/>attempt_count + 1, record attempt,<br/>status PENDING (immediate requeue) or FAILED if exhausted
        end
    end
```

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

Recovery of stale processing records is a separate path from ordinary delivery retry: it increments the attempt count and requeues the notification immediately (`next_attempt_at = now`) when attempts remain, or marks it `FAILED` once `attempt_count` reaches `NGW_MAX_ATTEMPTS`. The attempt count is incremented exactly once per completion and never exceeds `NGW_MAX_ATTEMPTS`.

## Security notes

- The controller logs notification type rather than recipient addresses or template data.
- The SMTP provider logs recipient counts rather than individual recipient addresses.
- BCC addresses are masked in API responses.
- Message bodies and template data are not intentionally logged by the normal controller and provider success paths.
- Error messages receive limited credential-pattern sanitization before persistence or provider logging. This is not a guarantee that all sensitive information is removed from every possible log entry.
- Production log access, retention and error-message redaction still require security review.
- API authentication and authorization are not yet implemented. NGW performs no token validation, no signature verification and no caller authorization on incoming requests.
- Production exposure requires the CMP-approved service-to-service security standard to be implemented and verified in NGW. Until then, NGW must not be exposed to production callers or untrusted networks.
- Do not commit `.env` files, credentials or database backups containing sensitive information. See `.gitignore`.

### Repository security review

A repository security and public-readiness review was performed on 4 December 2026.

- **Git history secret scan:** Gitleaks v8.30.1 scanned all 20 Git commits using its default rules and reported no leaks.
- **Postman collection:** Collection, folder and request-level authentication settings were reviewed. Valid example recipient addresses use reserved example domains; request bodies and test values were also reviewed.
- **Application configuration:** Tracked environment and application configuration files were reviewed. Database and SMTP credentials are supplied through environment-variable references. Local development uses the standard in-memory H2 configuration with the default `sa` account and an empty password.
- **README privacy checks:** No Windows local paths or private IPv4 addresses were detected. Localhost URLs are used for local development, and the email addresses found use reserved example domains.
- **Repository hygiene:** `.gitignore` excludes environment files, build output, local database files and backups. No tracked IDE metadata, log files or temporary files were found.

These checks represent a point-in-time review, not a guarantee that the repository is free of every possible sensitive value. Repeat the review before publishing significant changes or deploying the application.

## Testing and CI

The project includes automated tests covering API validation and request-size limits, notification persistence, recipient handling, idempotency, dispatcher behavior, template rendering, claim/completion/recovery logic, request filtering and database schema validation.

Delivery-path tests mock the `EmailProvider` port. They verify application behavior such as skipping delivery when SMTP is unconfigured and correct classification of success, retryable and permanent outcomes.

`SmtpEmailProviderTest` contains 11 unit tests covering `SmtpEmailProvider` itself: `isConfigured()` true/false combinations (missing host, sender or credentials; credentials optional when SMTP auth is disabled), `send()` refusal when unconfigured, correct construction of the MIME message (subject, sender, TO/CC/BCC recipients), credential-pattern sanitization in failure exceptions, and `connectivityCheck()` success, failure and unconfigured cases. These tests use a mocked `JavaMailSenderImpl` and do not perform real SMTP connectivity checks or real email delivery.

GitHub Actions runs on pushes and pull requests to `main`:

- A Java 21 job running `mvn clean verify` (H2-backed unit and integration tests; `MySQLSchemaValidationTest` is excluded from the default surefire run).
- A MySQL 8.4 integration job that runs `MySQLSchemaValidationTest` (`@ActiveProfiles("ci-mysql")`) against an isolated MySQL service container, using the `db/migration-mysql` migration set.

## Future work

- **Production SMTP approval:** obtain the CMP-approved company SMTP settings, sender authorization and deployment configuration, then verify controlled production delivery. Development/demo SMTP verification has been completed with a dedicated Gmail account; production SMTP approval remains pending. Automated retry and failure-classification tests are present, but real SMTP retry behavior has not been exercised in this Gmail delivery test.
- **Production database:** confirm the CMP-approved production database and deployment configuration.
- **Service-to-service authentication:** implement authentication and authorization according to the CMP security standard.
- **Kafka dispatcher:** implement a Kafka-based dispatcher if required by the agreed architecture.
- Additional notification channels through suitable provider abstractions.
- OAuth 2.0 SMTP authentication if required by the approved mail platform.
- Production monitoring, deployment and operational hardening.

