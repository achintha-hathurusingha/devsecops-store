# Architecture — Modern DevOps Store

## Overview

Modern DevOps Store is a containerized 3-tier e-commerce platform built as a **modular monolith** backend (Java 21 + Spring Boot 4.2) paired with a React + TypeScript SPA frontend, MySQL 8.4 (a patched build of the official image in CI/staging) for relational persistence, and Redis / Valkey 8 for product/category read caching.

```mermaid
flowchart LR
    Browser["Browser / Playwright E2E"] --> Nginx["Frontend Container (Nginx + React SPA)"]
    Nginx -->|/api, /actuator, /swagger-ui| Backend["Backend Container (Spring Boot 4 / Java 21)"]
    Backend --> MySQL[("MySQL 8.4 + Flyway V1-V6")]
    Backend --> Redis[("Redis / Valkey 8 Cache")]
```

## Layering & Modular Monolith Design

Each domain module (`auth`, `catalog`, `cart`, `order`, `seller`, `listing`, `deal`, `ledger`, `admin`) follows a strict Controller -> Service -> Repository boundary:

1. **Controllers**: Handle HTTP routing, Bean Validation (`@Valid`), OpenAPI annotations, and HTTP status codes.
2. **Services**: Own transactional boundaries, authorization checks, concurrency locking/retries, audit logging, and cache recovery/invalidation.
3. **Repositories**: Spring Data JPA interfaces with parameterized JPQL queries and allowlisted `Sort` mappings (unique `id` tie-breaker on every mode) to prevent SQL injection and non-deterministic pagination.
4. **Centralized Error Handling**: `GlobalExceptionHandler` maps validation, domain, concurrency (`409 Conflict`), and security exceptions to a consistent `ApiError` envelope including `correlationId`, without leaking stack traces.

## Security Design

- **Stateless JWT Authentication**: Signed with HMAC using `JWT_SECRET` (enforced >= 32 bytes at startup). The secret length selects HS256, HS384 (48+ bytes) or HS512 (64+ bytes).
- **Password Hashing**: `BCryptPasswordEncoder(12)` for all user accounts.
- **Role-Based Access Control (RBAC)**:
  - Public: `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `GET /api/v1/products/**`, `GET /api/v1/categories/**`, `GET /api/v1/listings/**`, `/actuator/health/**`, `/actuator/info`, `/v3/api-docs/**`, `/swagger-ui/**` (Swagger disabled in `prod`).
  - Authenticated (`CUSTOMER` / `ADMIN`): `/api/v1/auth/me`, `/api/v1/cart/**`, `/api/v1/orders/**`, `/api/v1/seller/**`.
  - Administrator (`ROLE_ADMIN` enforced at both `SecurityFilterChain` and `@PreAuthorize`): `/api/v1/admin/**` (including `/api/v1/admin/audit-logs`), `/actuator/metrics/**`.
- **Forwarded-Header Trust & Proxy Restrictions**:
  - `server.forward-headers-strategy` defaults to **`none`** in `application.yml` and `application-local.yml` so untrusted `X-Forwarded-For` / `X-Forwarded-Proto` headers are ignored unless explicitly enabled.
  - `application-staging.yml` trusts only loopback (`127\.0\.0\.1`) by default (override `TRUSTED_PROXY_REGEX` to match the exact controlled Nginx reverse proxy IP).
  - `application-prod.yml` trusts only the controlled ALB subnet regex (`10\.20\.1\.\d+|10\.20\.2\.\d+` by default; override via `TRUSTED_PROXY_REGEX`) — **never** broad RFC-1918 ranges. Always pair application-level proxy regexes with network-level controls (security groups / firewall rules restricting inbound backend traffic exclusively to the proxy/ALB security group).
- **Zero Hardcoded Credentials**: Database passwords, Valkey passwords, JWT secrets, and optional demo user passwords are injected strictly via environment variables or mounted secret files (`configtree:/run/secrets/`).
- **Non-Root Containers**: Backend runtime runs as unprivileged UID `10001`; frontend Nginx runtime runs as UID `101`.

## Concurrency, Idempotency & Inventory Integrity

- **Pessimistic + Optimistic + DB Defense-in-Depth**:
  - `OrderService` first locks the customer's `users` row, so one customer's checkouts run one at a time, and reads the cart as plain `(productId, quantity)` rows. No `Product` entity may be loaded before the product lock, because Hibernate would keep the earlier copy and ignore the locked stock value.
  - `OrderService` then acquires InnoDB `SELECT ... FOR UPDATE` locks in ascending product ID order during checkout. Consistent ordering reduces deadlock probability, **not** eliminates it completely (other transactions or index locks can still deadlock).
  - Therefore checkout runs inside a **bounded retry loop** (`CHECKOUT_RETRY_MAX_ATTEMPTS=3`, exponential backoff + jitter) for transient `DeadlockLoserDataAccessException`, `CannotAcquireLockException`, `PessimisticLockingFailureException`, `LockTimeoutException`, and `ObjectOptimisticLockingFailureException`, recording `store.checkout.db_retry` and `store.checkout.db_retry_exhausted`.
  - Cancelling an order locks the order row and returns its stock with an atomic `UPDATE`, so repeated or simultaneous cancellations restock only once.
  - `Product` also carries JPA `@Version` and MySQL enforces `CHECK (stock_quantity >= 0)`.
- **Checkout Idempotency (`checkout_idempotency`)**:
  - Supports optional `Idempotency-Key` header (`^[A-Za-z0-9._:-]{1,128}$`) scoped uniquely per `(user_id, idempotency_key)`.
  - Intent hash binds normalized `shippingAddress` **and** deterministic `cartSignature` (SHA-256 of sorted `productId:quantity`).
  - Duplicate detection executes **before** mutable cart validation and stock checks.
  - A `REQUIRES_NEW` `IN_PROGRESS` reservation handles simultaneous duplicate requests across multiple ECS replicas (`DataIntegrityViolationException` waits/resolves to the winner's committed order or returns `409 Conflict`).
  - Order creation, stock deduction, cart clear, and `COMPLETED` idempotency persistence commit atomically in one transaction.
  - Retention cleanup: `@Scheduled` `purgeExpiredIdempotencyKeys()` prunes records older than `IDEMPOTENCY_TTL_HOURS` (default `24h`).

## Sellers and Listings (Marketplace Phase 1)

- A seller profile belongs to one user account (`UNIQUE (user_id)`), so the same account can buy and sell and no new login role is needed. An administrator approves or rejects each application, but never their own.
- Applying locks the `users` row and then reads the profile with `FOR UPDATE`, so a double click creates one application. Decisions lock the profile row, so two administrators cannot both decide.
- Every query for managing a listing includes the seller's ID taken from the login, never from the request, so another seller's listing is simply not found. Changes lock the row first.
- An IMEI needs 15 digits and a correct check digit. Only the owner's responses contain it, and errors never repeat it.
- Public search returns only active listings of approved sellers. No IMEI digits are shown, because the first 8 only identify the model, so a few more would make the rest guessable.
- The database backs up the code's rules: `active_imei` is a generated column with a unique key, so one phone cannot be in two active listings, and photo slots `0` to `4` with a size check allow at most five photos of 2 MB per listing.
- Uploaded photos are decoded and saved as new JPEGs of at most about 1600 pixels per side. This removes GPS positions and anything hidden in the file, and the pixel count is checked before decoding so a small file cannot use up the memory.
- Photos are stored in MySQL behind `PhotoStorage`, so Phase 4 can move them to S3. Adding one locks the listing and runs as `READ_COMMITTED`, because the default level would count the photos from before the wait.

## Deals and Ledger (Marketplace Phase 2)

The site holds the buyer's money until they accept the item. Payments are pretend until Phase 3.

- `DealAction.allowed` is the only place that decides who may do what, and when. The API uses it to refuse actions, and sends the same list to the pages, so they cannot offer a wrong button.
- `DealService.move` is the only place where a status changes. It writes the history, the ledger and the listing in the same database transaction.
- Every change locks the deal and then checks it again. When a complaint and the automatic release happen together, one wins and the other gets `409 Conflict`.
- A generated column with a unique key lets the database refuse a second open deal for one item, even if the code had a bug.
- The timer runs every 30 seconds. Two servers can run it at once, because each deal is locked and checked again.
- Refunds are sent outside any database transaction and recorded afterwards. If the app stops in between, the refund is sent again with the same reference, so a payment provider must not refund one reference twice.
- The ledger is double-entry. `Ledger` refuses a transaction that does not balance, and has no method to change or delete one. A unique business key stops an event being posted twice.
- The commission is rounded down, in the seller's favour, and fixed when the deal starts.

**Known limits**

- Only the code protects ledger rows from being changed. A separate database user that can only read and add ledger rows needs changes to staging and AWS, and is planned with Phase 4.
- A payment of the wrong amount is refused, not kept for review. The pretend provider cannot cause this. PayHere can, so Phase 3 must handle it.
- Nobody is notified. Buyers and sellers must open the site to see that something changed.

## Redis Resilience & Caching Trade-Offs

- **Explicit Bounded TTLs**: `categories` defaults to `5m` (`CACHE_CATEGORIES_TTL`) and `products` defaults to `60s` (`CACHE_PRODUCTS_TTL`) to bound stale data lifetime.
- **Post-Commit Guarded Operations**: `ResilientCacheManager` wraps `RedisCache` with `ResilientCache` **underneath** `TransactionAwareCacheDecorator`. Deferred `afterCommit` evictions catch all Redis runtime errors, increment `store.cache.errors`, mark `CacheRecoveryCoordinator.invalidationMissed = true`, and never fail a committed checkout.
- **Recovery From Missed Invalidations**: While `invalidationMissed` is true, reads bypass Redis and hit authoritative MySQL. Once the cooldown (`CACHE_RECOVERY_COOLDOWN_MS=5000`) elapses and Redis responds again, `CacheRecoveryCoordinator` clears registered caches to purge stale entries (e.g., pre-purchase stock counts) before resuming cached reads, recording `store.cache.recovery_clear`.
- **Availability Caveat**: This design improves fault tolerance during transient Redis outages, **not** guaranteed 100% availability — sustained Redis loss shifts read traffic onto MySQL and is bounded by HikariCP pool limits. MySQL remains strictly authoritative for all checkout stock validation and writes.
- **TLS & Auth**: `REDIS_PASSWORD` and `REDIS_SSL_ENABLED` (`true` in `prod` profile) are supported alongside explicit connect/command/shutdown timeouts.

## Admin Audit Logging & Data Minimization

- Every admin mutation (`PRODUCT_CREATED`, `PRODUCT_UPDATED`, `PRODUCT_STOCK_UPDATED`, `PRODUCT_FEATURED_TOGGLED`, `ORDER_STATUS_UPDATED`, `SELLER_APPROVED`, `SELLER_REJECTED`) writes to `admin_audit_logs` inside the **same DB transaction** as the mutation.
- Captures `actor_email`, `action`, `entity_type`, `entity_id`, `correlation_id`, sanitized `details` (<= 500 chars, newlines stripped, never credentials/tokens/shipping addresses), and `created_at`.
- Retention cleanup: `@Scheduled` `purgeExpiredAuditLogs()` removes entries older than `AUDIT_RETENTION_DAYS` (default `90`).

## ECS Database Connection Budgeting (HikariCP)

With default `DB_POOL_MAX_SIZE=10` per task:

| ECS Backend Tasks | Max Pooled Connections | Notes |
| --- | --- | --- |
| 2 (steady minimum) | 20 | Baseline Multi-AZ HA |
| 4 | 40 | Moderate autoscaling |
| 6 (target max) | 60 | Autoscaling cap |
| 12 (200% rolling surge) | 120 | Size RDS `max_connections` accordingly (or lower `DB_POOL_MAX_SIZE` to `5–6` on `db.t4g.micro`/`small` tiers) |

Reserve headroom above peak surge connections for Flyway, monitoring, and admin sessions (for example, `>= 25%` headroom on RDS `max_connections`).

## Observability & Release Metadata

- **Structured ECS JSON Logging**: `LOG_FORMAT=ecs` enriched automatically with SLF4J MDC `correlationId` (`CorrelationIdFilter`).
- **Health Probes**: `/actuator/health`, `/actuator/health/liveness`, and `/actuator/health/readiness` (`readinessState,db`).
- **Release Identification**: `spring-boot:build-info` + `ReleaseInfoContributor` expose safe metadata (`name`, `environment`, `version`, `commit`) at `/actuator/info` with `management.info.env.enabled=false`.
- **Custom Micrometer Metrics**: `store.checkout.success`, `store.checkout.failure`, `store.checkout.db_retry`, `store.checkout.db_retry_exhausted`, `store.checkout.idempotent_replay`, `store.checkout.idempotent_conflict`, `store.cache.errors`, `store.cache.recovery_clear`, `store.admin.audit.events`.

See [ROLLING_DEPLOYMENT_AND_MIGRATIONS.md](ROLLING_DEPLOYMENT_AND_MIGRATIONS.md) for expand-only V3 to V6 migration safety, mixed-version `@Version` considerations, and rollback procedures.
