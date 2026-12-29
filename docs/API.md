# REST API Reference — Modern DevOps Store

Interactive OpenAPI / Swagger UI is available when the backend is running (`SPRINGDOC_ENABLED=true`, disabled by default in `prod` profile):
- **Swagger UI**: `http://localhost:8080/swagger-ui.html` (or `http://localhost:3000/swagger-ui/index.html` via Docker Compose)
- **OpenAPI JSON**: `http://localhost:8080/v3/api-docs`

All protected endpoints require an `Authorization: Bearer <jwt>` header.

## Common Headers

| Header | Direction | Description |
| --- | --- | --- |
| `X-Correlation-Id` | Request / Response | Optional safe correlation ID (`^[A-Za-z0-9._-]{1,64}$`); echoed on responses and written to structured ECS logs (`correlationId`). Invalid/missing values are replaced with a generated UUID. |
| `Idempotency-Key` | Request | Optional key (`^[A-Za-z0-9._:-]{1,128}$`) on `POST /api/v1/orders/checkout` for safe retries across replicas. |
| `Idempotency-Replayed` | Response | Returned as `true` (`200 OK`) when an idempotent checkout replay returns a previously created order. |

## Authentication (`/api/v1/auth`)

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `POST` | `/api/v1/auth/register` | Public | Register a new `CUSTOMER` account and return JWT + profile (`201 Created`). |
| `POST` | `/api/v1/auth/login` | Public | Authenticate with email/password and return JWT + profile (`200 OK`). |
| `GET` | `/api/v1/auth/me` | Bearer | Return the currently authenticated user's profile (`200 OK`). |

## Product Catalogue (`/api/v1`)

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/v1/categories` | Public | List all categories sorted by name (Redis cached, configurable TTL). |
| `GET` | `/api/v1/products` | Public | Backward-compatible array response. Optional query params: `category`, `q`, `minPrice`, `maxPrice`, `featured`, `inStock`, `sort`. |
| `GET` | `/api/v1/products/search` | Public | Paginated search returning `PagedResponse<ProductResponse>` (`items`, `page`, `size`, `totalElements`, `totalPages`, `hasNext`, `hasPrevious`, `sort`). Params: `category`, `q`, `minPrice`, `maxPrice`, `featured`, `inStock`, `sort`, `page` (default `0`), `size` (default `8`, max `50`). |
| `GET` | `/api/v1/products/{id}` | Public | Fetch single product details by ID (Redis cached). Inactive products return `404 Not Found`. |

### Allowlisted `sort` values
All sort modes include a unique `id` tie-breaker for deterministic pagination:
- `featured` (default): `featured DESC, id ASC`
- `price_asc`: `price ASC, id ASC`
- `price_desc`: `price DESC, id ASC`
- `name_asc`: `name ASC, id ASC`
- `newest`: `createdAt DESC, id DESC`

Unknown `sort` values return `400 Bad Request`.

## Shopping Cart (`/api/v1/cart`)

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/v1/cart` | Bearer | Retrieve current user's cart items, total count, subtotal, and deterministic `cartSignature` (SHA-256 of sorted `productId:quantity`). |
| `POST` | `/api/v1/cart/items` | Bearer | Add product `{ productId, quantity }` (validates active status & stock). |
| `PATCH` | `/api/v1/cart/items/{itemId}` | Bearer | Update item quantity `{ quantity }` (validates ownership & stock). |
| `DELETE` | `/api/v1/cart/items/{itemId}` | Bearer | Remove a single item from the cart. |
| `DELETE` | `/api/v1/cart` | Bearer | Clear all items from the cart (`204 No Content`). |

## Orders & Tracking (`/api/v1/orders`)

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `POST` | `/api/v1/orders/checkout` | Bearer | Convert cart into a `PAID` order using pessimistic row locking + bounded retries. Accepts `{ shippingAddress, cartSignature? }` and optional `Idempotency-Key` header. Returns `201 Created` (fresh), `200 OK` + `Idempotency-Replayed: true` (idempotent replay), `409 Conflict` (key reused with different intent or in-progress contention). |
| `GET` | `/api/v1/orders` | Bearer | List authenticated user's order history (newest first). |
| `GET` | `/api/v1/orders/track/{orderNumber}` | Bearer | Track an order by `orderNumber` (accessible to owner or `ADMIN`). |

## Listings (`/api/v1/listings`)

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/v1/listings` | Public | Paginated search of active listings. Optional params: `q` (brand, model and title), `deviceType`, `condition`, `district`, `minPrice`, `maxPrice`, `minStorage`, `sort` (`newest`, `price_asc`, `price_desc`), `page` (default `0`), `size` (default `12`, max `50`). |
| `GET` | `/api/v1/listings/{id}` | Public | One active listing. `newPriceLkr` is what the seller says it costs new, or `null`. Paused listings return `404 Not Found`. |
| `GET` | `/api/v1/listings/{id}/photos/{photoId}` | Public | A photo of an active listing as JPEG. Browsers may keep it for 5 minutes. The IDs are in `photoIds`, and the first one is the cover. |

Public responses never contain any part of an IMEI, or the seller's phone number or email.

## Sellers (`/api/v1/seller`)

One account can both buy and sell. Applications use made-up details only: never send identity document or bank account numbers.

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/v1/seller/profile` | Bearer | Your own seller profile, or `404 Not Found` if you never applied. |
| `POST` | `/api/v1/seller/profile` | Bearer | Apply with `{ displayName, district, phone, bio }` (`201 Created`). Also used to apply again after a rejection. Returns `409 Conflict` while an application is pending or already approved. |
| `GET` | `/api/v1/seller/listings` | Approved seller | Your own listings, newest first (`page`, `size` max `50`). |
| `GET` | `/api/v1/seller/listings/{id}` | Approved seller | One of your own listings, including its full IMEI. |
| `POST` | `/api/v1/seller/listings` | Approved seller | Create an active listing. `newPriceLkr` must be higher than `priceLkr`. Send `{ deviceType, title, brand, model, description, condition, storageGb, batteryHealth?, imei, priceLkr, newPriceLkr? }` (`201 Created`). Phones need a valid 15-digit IMEI and laptops must not have one. |
| `PUT` | `/api/v1/seller/listings/{id}` | Approved seller | Replace the details of your own listing. |
| `POST` | `/api/v1/seller/listings/{id}/pause` | Approved seller | Hide your listing from buyers. |
| `POST` | `/api/v1/seller/listings/{id}/resume` | Approved seller | Show it again. |
| `POST` | `/api/v1/seller/listings/{id}/photos` | Approved seller | Add a photo as multipart field `file` (`201 Created`). JPEG or PNG, at most 2 MB and 5 per listing. Returns `409 Conflict` when all 5 places are used and `413` when the file is too large. |
| `GET` | `/api/v1/seller/listings/{id}/photos/{photoId}` | Approved seller | Your own photo, even while the listing is paused. |
| `DELETE` | `/api/v1/seller/listings/{id}/photos/{photoId}` | Approved seller | Delete your own photo. |

Anyone who is not an approved seller gets `403 Forbidden`. Another seller's listing returns `404 Not Found`. Creating, editing or resuming a listing returns `409 Conflict` when the same IMEI is already in an active listing.

A listing that is reserved or sold (`saleState`) cannot be changed: every write returns `409 Conflict`.

## Deals (`/api/v1/deals`)

Buying with the money held by the site. **Test money only.** The full state diagram is in [MARKETPLACE_PLAN.md](MARKETPLACE_PLAN.md).

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `POST` | `/api/v1/deals` | Bearer | Reserve an item with `{ listingId, expectedPriceLkr, deliveryAddress }` (`201 Created`). Needs an `Idempotency-Key` header of 8 to 64 letters, digits or dashes. Repeating a key returns the same deal. |
| `GET` | `/api/v1/deals` | Bearer | Your own deals, newest first (`role`: `BUYER` or `SELLER`, `page`, `size` max `50`). |
| `GET` | `/api/v1/deals/{id}` | Buyer or seller | One deal with its history. `summary.actions` lists what you can do now. |
| `GET` | `/api/v1/deals/{id}/photos/{photoId}` | Buyer or seller | A photo of the item, which is no longer public once it is reserved. |
| `POST` | `/api/v1/deals/{id}/pay` | Buyer | Pay the full price with test money. |
| `POST` | `/api/v1/deals/{id}/cancel` | Buyer or seller | Cancel before the item is sent. A payment is refunded. |
| `POST` | `/api/v1/deals/{id}/ship` | Seller | Send `{ carrier, trackingNumber }`. |
| `POST` | `/api/v1/deals/{id}/confirm-delivery` | Buyer | The item arrived. Starts the time to check it. |
| `POST` | `/api/v1/deals/{id}/accept` | Buyer | Release the money to the seller. |
| `POST` | `/api/v1/deals/{id}/report-problem` | Buyer | Stop the money and ask a moderator, with `{ note }`. |
| `POST` | `/api/v1/deals/{id}/report-delivered` | Seller | Ask a moderator to look when the buyer does not confirm, with `{ note }`. |
| `GET` | `/api/v1/seller/balance` | Bearer | What the site owes you for completed sales. |

Someone else's deal returns `404 Not Found`. An action that is not allowed now returns `409 Conflict`, as do an item that someone else reserved, a price that has changed, your own item, and a fourth unpaid reservation.

## Moderation (`/api/v1/moderation/deals`)

Requires `ROLE_MODERATOR` or `ROLE_ADMIN`. A deal can be seen here only while it is disputed.

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/v1/moderation/deals` | Moderator | Disputed deals, longest waiting first (`page`, `size` max `50`). |
| `GET` | `/api/v1/moderation/deals/{id}` | Moderator | One disputed deal, without the delivery address. |
| `GET` | `/api/v1/moderation/deals/{id}/photos/{photoId}` | Moderator | A photo of the item. |
| `POST` | `/api/v1/moderation/deals/{id}/release` | Moderator | Side with the seller, with `{ note }`. |
| `POST` | `/api/v1/moderation/deals/{id}/refund` | Moderator | Side with the buyer, with `{ note }`. |

Settling your own deal returns `409 Conflict`. Every decision is written to the audit log.

## Admin Operations (`/api/v1/admin`)

Requires `ROLE_ADMIN`. Non-admin tokens receive `403 Forbidden`. All mutations persist an atomic audit record in `admin_audit_logs`.

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/v1/admin/products` | Admin | List all products including inactive items. |
| `POST` | `/api/v1/admin/products` | Admin | Create a new product (`featured` optional, defaults to `false`) and evict product cache (`201 Created`). |
| `PUT` | `/api/v1/admin/products/{id}` | Admin | Update product metadata. When `featured` is omitted (`null`), the existing value is preserved. |
| `PATCH` | `/api/v1/admin/products/{id}/stock` | Admin | Update inventory quantity `{ stockQuantity }`. |
| `PATCH` | `/api/v1/admin/products/{id}/featured` | Admin | Toggle featured flag `{ featured }`. |
| `GET` | `/api/v1/admin/orders` | Admin | List all customer orders across the store. |
| `PATCH` | `/api/v1/admin/orders/{id}/status` | Admin | Update order status (`PLACED`, `PAID`, `PROCESSING`, `SHIPPED`, `DELIVERED`, `CANCELLED`) and optional `trackingNumber`. Orders move forward only and can be cancelled until they ship; other changes return `409 Conflict`. Cancelling returns the items to stock. |
| `GET` | `/api/v1/admin/sellers` | Admin | Paginated seller applications, oldest first (`page`, `size` max `50`, optional `status`: `PENDING`, `APPROVED`, `REJECTED`). |
| `POST` | `/api/v1/admin/sellers/{id}/approve` | Admin | Approve a pending application. Returns `409 Conflict` if it was already decided or is your own. |
| `POST` | `/api/v1/admin/sellers/{id}/reject` | Admin | Reject a pending application with `{ reason }`, which the applicant can see. Same `409` rules. |
| `GET` | `/api/v1/admin/ledger` | Admin | Account balances added up from every ledger entry, and whether the books balance. |
| `GET` | `/api/v1/admin/audit-logs` | Admin | Paginated read-only admin mutation audit log (`page`, `size`, optional `action`, `entityType`). |

## Observability (`/actuator`)

| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/actuator/health` | Public | Application health summary (`UP` / `DOWN`). `show-details` defaults to `when_authorized` (`never` in `prod`). |
| `GET` | `/actuator/health/liveness` | Public | Container liveness probe (`livenessState`). |
| `GET` | `/actuator/health/readiness` | Public | Container readiness probe (`readinessState,db`). Excludes Redis so transient cache issues degrade gracefully without restart loops. |
| `GET` | `/actuator/info` | Public | Safe build and release metadata (`build.*`, `release.name`, `release.environment`, `release.version`, `release.commit`). |
| `GET` | `/actuator/metrics/**` | Admin | Micrometer metrics including `store.checkout.*`, `store.cache.*`, and `store.admin.audit.events`. |

## Standard Error Response

```json
{
  "timestamp": "2026-12-21T00:00:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/api/v1/auth/register",
  "correlationId": "4e1c2f7a-8b90-4c11-9d22-3b6a7c8d9e0f",
  "fieldErrors": {
    "email": "Invalid email format"
  }
}
```
