# Scam Report API

A Spring Boot backend for reporting suspicious phone-number activity. Reports from distinct
users contribute to automatically generated warnings. The API supports public warning lookup
and synchronization, user-submitted disputes, moderator review, configurable warning rules,
and administrator-managed impersonation categories.

The project is a layered modular monolith: controllers handle HTTP, services implement business
rules and transaction boundaries, repositories access PostgreSQL, and JPA entities represent
the persisted domain. Flyway manages schema changes.

## Requirements

- Java 25
- Docker with Docker Compose (local PostgreSQL and Testcontainers tests)
- Gradle Wrapper (included)

## Run locally

Create local configuration and secrets:

```shell
cp .env.example .env
```

Set a unique `POSTGRES_PASSWORD` and generate a Base64 JWT secret of at least 256 bits:

```shell
openssl rand -base64 32
```

Start PostgreSQL and the backend:

```shell
docker compose up -d postgres
./gradlew bootRun
```

Flyway applies migrations automatically at startup. The local database defaults to port 5432;
database name, username, password, and port are configurable in `.env`.

The connection pool is declared in `config/DatabaseConfiguration` (HikariCP) and reads its values
from `spring.datasource.*` in `application.properties`. Optional pool settings:
`DB_POOL_MAX_SIZE` (default 10) and `DB_CONNECTION_TIMEOUT_MS` (default 30000).

Browser origins allowed by CORS are set with `CORS_ALLOWED_ORIGINS`, a comma-separated list
(default `http://localhost:5173`), for example
`CORS_ALLOWED_ORIGINS=http://localhost:5173,https://app.example.com`. CORS applies only to
browsers; the mobile app is not affected.

## API documentation

- Swagger UI: <http://localhost:8080/swagger-ui/index.html>
- OpenAPI JSON: <http://localhost:8080/v3/api-docs>

The API is versioned under `/api/v1`. Public endpoints include active category lookup,
active warning lookup, and warning synchronization. Reporting and disputes require a JWT.
Administrative endpoints require `ADMIN`; dispute review requires `MODERATOR` or `ADMIN`.

### Error responses

Every error, including 401, 403 and 500, has the same body: a stable code and one general sentence.
Internal details (exception messages, stack traces, paths) are never returned.

```json
{"code": "VALIDATION_FAILED", "message": "Invalid request: email must be a well-formed email address"}
```

Common codes: `VALIDATION_FAILED`, `MALFORMED_REQUEST`, `INVALID_PARAMETER`, `INVALID_PHONE_NUMBER`, `INVALID_CREDENTIALS`,
`UNAUTHORIZED`, `FORBIDDEN`, `RESOURCE_NOT_FOUND`, `CATEGORY_NOT_FOUND`, `DISPUTE_CONFLICT`,
`CONCURRENT_MODIFICATION` (409: the record was changed by a simultaneous request), `INTERNAL_ERROR`.

### Manual number check

`GET /api/v1/phone-numbers/{phoneNumber}/warning` normalizes the number and returns
`{"phoneNumber": "+37255512345", "warning": {...}}`, or `"warning": null` when there is no active
warning. A `null` warning does not mean the number is safe. The number must include its
international calling code. It is passed in the path, not the query string, because a raw `+` in a
query string is decoded as a space. Automatic checks of incoming calls are done by the mobile app
against its locally synchronized warnings, not by this endpoint.

## Authentication and a basic flow

Registering always creates a `USER` account:

```shell
curl -X POST http://localhost:8080/api/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"person@example.com","password":"StrongPassword123!"}'
```

Login at `POST /api/v1/auth/login`; use the returned `accessToken` as
`Authorization: Bearer <token>` on protected endpoints. Access tokens expire after 15 minutes.

Submit an authenticated report with an international phone number, an active category code,
incident date, and communication channel:

```json
{
  "phoneNumber": "+372 5123 4567",
  "categoryCode": "POLICE",
  "incidentDate": "2026-11-24",
  "communicationChannel": "PHONE_CALL",
  "description": "Optional plain-text details"
}
```

The initial warning threshold is two distinct reporting users per phone number. The default
inactivity expiration is 60 days. Admins can update both settings; changing either triggers
recalculation as documented in Swagger.

A dispute can only change an active warning. When a warning stops being active (withdrawn through
an accepted dispute, expired, or below the threshold), its disputes still awaiting review are
closed automatically with status `CLOSED`, no reviewer and an explanatory comment, so they leave
the review queue.

Category updates use optimistic locking: `PUT /api/v1/admin/categories/{id}` must carry the
`version` returned when the category was read. If another administrator changed the category in
the meantime, the update is rejected with `409 CONCURRENT_MODIFICATION`; reload and try again.

To grant a local development account the `ADMIN` role, register it first and update its role in
the local PostgreSQL database. Never expose this operation through public self-registration.

## Warning synchronization

Call `GET /api/v1/sync/warnings` for an initial snapshot of active warnings. Store the returned
`syncTime`. For subsequent calls, pass it as `updatedAfter`, for example:

```text
GET /api/v1/sync/warnings?updatedAfter=2026-11-25T08:30:00Z
```

Incremental results include changed warning states, including inactive states, so clients can
update their local copy. Use the server-provided cursor, not the device clock.

## Tests

Run the complete test suite:

```shell
./gradlew test
```

The tests follow the test pyramid:

- **Unit tests** (JUnit 5, Mockito, AssertJ) need neither Spring nor a database. The warning
  rules (threshold, dominant category, tie-breaking, expiration cutoff) live in the plain class
  `WarningRules` and are tested in `WarningRulesTest`; `WarningServiceTest` checks that the service
  applies those decisions.
- **Integration tests** use PostgreSQL 16 through Testcontainers and require Docker. They cover
  Flyway migrations, the counted-report SQL query, constraints, security (401/403) and the HTTP
  API through MockMvc.
- **Concurrency tests** (`ConcurrencyIntegrationTest`) release several threads at the same moment:
  simultaneous first reports of a new number must all succeed and create exactly one active
  warning, and simultaneous reviews of one dispute must let exactly one moderator decide while the
  others receive `409 DISPUTE_CONFLICT`, and simultaneous creation of one category code must create
  it once while the others receive `409 CATEGORY_CODE_ALREADY_EXISTS`.
- **End-to-end tests** (`ScamReportEndToEndTest`, RestAssured) start the whole application on a
  random port. The first flow covers registration, login, report submission by two users, warning
  creation, manual check and initial synchronization. The second covers dispute submission, a
  regular user being refused the review, moderator acceptance, warning withdrawal and incremental
  synchronization of the withdrawn state.

## Logging

Log4j2 writes to standard output and `logs/application.log`. The active file rolls daily or at
10 MB; compressed archives under `logs/archive` are retained for 14 days. Configure `APP_LOG_DIR`
to change the directory and `LOG_LEVEL` to change the root level. The local `logs/` directory is
ignored by Git. Sensitive credentials, tokens, report descriptions, and dispute reasons are not
written to application logs.

## Main endpoints

| Purpose | Endpoint | Access |
|---|---|---|
| Register / login / current account | `/api/v1/auth/*` | Register/login public; current account requires JWT |
| List active categories | `GET /api/v1/categories` | Public |
| Create report | `POST /api/v1/reports` | JWT |
| List my reports (newest first) | `GET /api/v1/reports/mine` | JWT |
| List active warnings | `GET /api/v1/warnings` | Public |
| Check one number manually | `GET /api/v1/phone-numbers/{phoneNumber}/warning` | Public |
| Synchronize warnings | `GET /api/v1/sync/warnings` | Public |
| Submit a dispute | `POST /api/v1/warnings/{warningId}/disputes` | JWT |
| List my disputes with review outcome | `GET /api/v1/disputes/mine` | JWT |
| Dispute queue (`SUBMITTED`, default) or history (`?status=ACCEPTED` / `REJECTED` / `CLOSED`) | `GET /api/v1/moderation/disputes` | MODERATOR or ADMIN |
| Review a dispute | `PUT /api/v1/moderation/disputes/{disputeId}` | MODERATOR or ADMIN |
| Manage categories and warning settings | `/api/v1/admin/**` | ADMIN |

## Known limitations

- Warnings are risk information based on user-submitted reports, not proof of wrongdoing. The
  backend does not verify reports or identify the owner of a number.
- The absence of a warning does not guarantee that a number is safe, and caller ID can be spoofed.
- Incoming calls are checked by the mobile app against its synchronized local copy; the backend
  only offers synchronization and the manual number check.
- Out of the MVP scope: e-mail verification, password reset, refresh tokens, external identity
  providers, editing or deleting reports, file uploads and push notifications.
- Access tokens cannot be revoked before they expire; a token of a deleted account is rejected
  (`ACCOUNT_NOT_FOUND`).
- Synchronization responses are not paginated; this is sufficient for the expected number of
  warnings.
- The daily expiration job evaluates all active warnings in one transaction with a query per
  warning. Recalculation after a threshold change already uses a short transaction per number.
- There is no endpoint for assigning roles; `MODERATOR` and `ADMIN` are granted in the database.
