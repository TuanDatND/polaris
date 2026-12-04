# Polaris — Declarative Docker Container Control Plane

Polaris is a lightweight multi-tenant Docker container control plane built with **Java 21** and **Spring Boot 3.5**. It provides tenant quota admission, stateless JWT & Google Login authentication, multi-tenant membership isolation, and a PostgreSQL-backed declarative reconciliation engine for container lifecycle management.

---

## Key Features

- **Declarative State Reconciliation**: Separates **desired state** (`RUNNING`, `STOPPED`, `DELETED`), **current state**, and **provider observed state** with monotonic `generation` tracking and a pure-function planner (`InstanceReconcilePlanner`).
- **Durable PostgreSQL Work Queue & Bounded Concurrency**: Uses `FOR UPDATE SKIP LOCKED` with per-instance coalescing (`reconcile_requests`), configurable `N` worker lanes (`ReconcileLane`), independent lease recovery (`ReconcileLeaseRecoveryWorker`), and graceful `SmartLifecycle` shutdown.
- **Lease Heartbeat & Cycle Deadline**: `ReconcileLeaseHeartbeatWorker` periodically extends active leases (`heartbeat-interval`) up to a hard `max-cycle-duration` ceiling to prevent premature lease recovery during slow Docker operations without allowing infinite hangs.
- **Tenant Quota Admission & Idempotent Release**: Atomic CPU, RAM, and instance-count quota reservation protected by PostgreSQL `CHECK` constraints, consistent lock ordering (`tenant → instance → request`), and one-time quota release upon confirmed deletion.
- **Stateless JWT Auth, Refresh Token Rotation & Google Login**:
  - Local registration/login (`BCrypt`) and Google Sign-In (`POST /api/v1/auth/google`, verified via Google JWKS `RS256`).
  - Short-lived `HS256` Access JWTs (`15m`) paired with opaque Refresh Tokens (`7d`, stored as `SHA-256` hashes in PostgreSQL) featuring `FOR UPDATE` rotation and `family_id` reuse detection.
  - Multi-tenant isolation enforced on every `/api/v1/instances/**` endpoint via `ACTIVE` `tenant_memberships` checks.
- **Docker Compute Provider**: `ComputeProvider` abstraction implemented with `docker-java` (`httpclient5`), labeling containers (`polaris.managed`, `polaris.instance_id`, `polaris.tenant_id`) for orphan adoption and drift repair.

---

## Architecture Overview

```text
Client (Bearer JWT + X-Tenant-Id)
  │
  ├──► /api/v1/auth/** ──► AuthService (BCrypt / Google JWKS) ──► TokenService (HS256 JWT + SHA-256 Refresh Token)
  │
  └──► /api/v1/instances/** ──► TenantAccessService (ACTIVE membership check)
                                  │
                                  ▼ (TX: lock tenant/instance, reserve quota, upsert reconcile_requests)
                            PostgreSQL (Flyway V1–V7)
                                  │
                                  ▼ (FOR UPDATE SKIP LOCKED)
                     ReconcileWorker (SmartLifecycle)
                       ├── N ReconcileLanes (observe → prepare → validate → act → finalize)
                       ├── ReconcileLeaseHeartbeatWorker (renew up to max-cycle-duration)
                       └── ReconcileLeaseRecoveryWorker (reclaim expired RUNNING leases)
                                  │
                                  ▼
                         DockerComputeProvider (Docker Engine)
```

---

## Tech Stack

- **Backend**: Java 21, Spring Boot 3.5, Spring Web, Spring Validation, Spring Data JPA
- **Security**: Spring Security, OAuth2 Resource Server (Nimbus JOSE/JWT for HS256 & Google JWKS RS256), BCrypt
- **Database & Migration**: PostgreSQL 15+, Flyway (`V1`–`V7`)
- **Container Runtime**: Docker Java SDK (`docker-java` + `httpclient5`)
- **Observability & Docs**: Spring Boot Actuator, Micrometer + Prometheus, Springdoc OpenAPI
- **Testing & Build**: JUnit 5, Mockito, MockMvc, Testcontainers (PostgreSQL), Gradle Kotlin DSL

---

## API Summary

### Authentication (`/api/v1/auth`)
- `POST /api/v1/auth/register` — Register a local user (auto-creates a personal tenant if `tenantId` is omitted)
- `POST /api/v1/auth/login` — Authenticate with username/password and receive Access + Refresh tokens
- `POST /api/v1/auth/google` — Verify Google `idToken` via Google JWKS and issue Polaris Access + Refresh tokens
- `POST /api/v1/auth/refresh` — Rotate Refresh Token (with `family_id` reuse detection)
- `POST /api/v1/auth/logout` — Revoke Refresh Token idempotently

### Tenants & Instances (Requires `Authorization: Bearer <accessToken>`)
- `GET /api/v1/tenants` — List `ACTIVE` tenants for the authenticated user
- `POST /api/v1/tenants` — Create a new tenant and attach the caller as an `ACTIVE` member
- `POST /api/v1/instances` — Request instance creation (`202 Accepted`, requires `X-Tenant-Id`)
- `GET /api/v1/instances/{id}` — Get instance state & reconciliation metadata
- `GET /api/v1/instances/{id}/reconciliation` — Get queue status, generation, failure count, and lease info
- `POST /api/v1/instances/{id}/start` — Set desired state to `RUNNING`
- `POST /api/v1/instances/{id}/stop` — Set desired state to `STOPPED`
- `DELETE /api/v1/instances/{id}` — Set desired state to `DELETED` and release quota once `MISSING`

---

## Running Locally

### Prerequisites
- JDK 21
- Docker Engine / Docker Desktop (for container provisioning and Testcontainers integration tests)
- PostgreSQL 15+ (or use `docker-compose.yml`)

### Start with Docker Compose
```bash
docker compose up --build
```

### Run with Gradle (`dev` profile)
Ensure PostgreSQL is running (matching `src/main/resources/application-dev.yml` or environment overrides):
```bash
./gradlew bootRun
```

### Key Environment Variables
| Variable | Purpose | Default (`dev`) |
|---|---|---|
| `SPRING_DATASOURCE_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5432/polaris` |
| `SPRING_DATASOURCE_USERNAME` | Database username | `postgres` |
| `SPRING_DATASOURCE_PASSWORD` | Database password | `12345` |
| `JWT_SECRET` | HS256 signing secret (>= 32 bytes) | Dev placeholder in `application-dev.yml` |
| `GOOGLE_CLIENT_ID` | Google OAuth2 Client ID for `/api/v1/auth/google` | Empty (disabled until set) |
| `POLARIS_RECONCILE_WORKER_CONCURRENCY` | Number of concurrent reconcile lanes | `1` |

---

## Running Tests

```bash
./gradlew test
```

- Pure unit tests and MockMvc security tests run without external dependencies.
- PostgreSQL integration tests (`@Testcontainers(disabledWithoutDocker = true)`) automatically run when Docker is available and skip gracefully when Docker is not running.
