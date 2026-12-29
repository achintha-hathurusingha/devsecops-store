# Rolling Deployment & Database Migration Strategy

## 1. Expand-Only Schema Policy (V3 to V6)

These migrations are strictly **additive (expand-only)** so old (`v1`) and new (`v2`) ECS replicas can run concurrently against the same MySQL 8.4 database during rolling updates and roll back without destructive DDL:

| Migration | Change | Old (`v1`) Compatibility | Rollback Safety |
|---|---|---|---|
| `V3__catalog_featured_and_inventory_version.sql` | Adds `products.featured` (`DEFAULT FALSE`), `products.version` (`DEFAULT 0`), `CHECK (stock_quantity >= 0)`, composite indexes `(active, featured, id)` and `(active, price, id)`, and flags 3 flagship seed SKUs `featured = TRUE`. | Old `INSERT` statements omitting `featured`/`version` succeed using column defaults. Old `SELECT` statements ignore the new columns. | Safe — no columns dropped, renamed, or tightened to `NOT NULL` without a default. |
| `V4__checkout_idempotency_and_admin_audit.sql` | Creates new tables `checkout_idempotency` and `admin_audit_logs`. | Completely invisible to `v1` code; existing `orders`, `order_items`, `cart_items`, and `users` tables are unaltered. | Safe — tables remain dormant if rolling back to `v1`. |
| `V5__sellers_and_listings.sql` | Creates new tables `seller_profiles`, `listings` and `listing_photos`. | Invisible to older code; no existing table is altered. | Safe — tables remain dormant after a rollback. |
| `V5_1__listing_new_price.sql` | Adds the optional column `listings.new_price_lkr`. | Older versions ignore it, and existing rows stay `NULL`. | Safe - the column stays unused if rolling back. |
| `V6__deals_and_ledger.sql` | Creates the deal and ledger tables, and adds `listings.sale_state` with the default `FOR_SALE`. | Older versions ignore the column, so they still show reserved items and let the seller edit them. They cannot sell anything. | Pause sales first. Rolling back stops the timers, so open deals wait until the new version is back. Do not give anyone the `MODERATOR` role before every server is updated, because older versions cannot read it. |

### Pre-Flight Data Validation (Before Applying V3)
MySQL 8.4 validates existing rows when adding `chk_products_stock_non_negative`. Run this check on any pre-existing database before deploying:

```sql
SELECT id, sku, stock_quantity
FROM products
WHERE stock_quantity < 0;
```

Zero rows must be returned before Flyway runs `V3`.

## 2. Mixed-Version Inventory Concurrency (`@Version` Caveat)

Schema compatibility alone does **not** make concurrent writers equivalent:

- During a rolling deploy, an old `v1` replica executes `UPDATE products SET stock_quantity = ...` **without** incrementing `products.version`.
- Therefore, optimistic locking (`@Version`) alone cannot protect against a `v1` writer racing a `v2` writer.
- **How `v2` mitigates this during rollout**:
  - `v2` checkout acquires InnoDB **`SELECT ... FOR UPDATE` pessimistic row locks** in ascending product ID order, reads the authoritative MySQL `stock_quantity` committed by either `v1` or `v2`, and relies on the database `CHECK (stock_quantity >= 0)` constraint to reject negative stock.
  - Even when `v1` decrements stock without bumping `version`, `v2`'s subsequent checkout reads the updated `stock_quantity` accurately under `FOR UPDATE` (verified in `StoreFlowIT.checkoutUsesStockCommittedByLegacyWriterWhileItWaitedForTheLock`).
- **What `v2` cannot prevent**: `v1` reads stock without a lock and writes back an absolute value, so a `v1` checkout can still overwrite a `v2` sale and oversell. `CHECK (stock_quantity >= 0)` does not catch this, because the overwritten value is not negative. Keep the mixed-version window short, or pause checkout during the rollout.
- **Recommended ECS Rollout Procedure**:
  1. Verify pre-flight query returns 0 negative-stock rows.
  2. Run Flyway migration once (single startup or dedicated migration task). Note Flyway uses MySQL advisory locking (`GET_LOCK`) across concurrent startups.
  3. Drain `v1` tasks promptly during rolling update (`minimumHealthyPercent: 100`, `maximumPercent: 200` within DB connection budget) and avoid pausing mid-rollout with mixed `v1`/`v2` admin writers.
  4. Monitor `store.checkout.db_retry`, `store.checkout.db_retry_exhausted`, and HTTP `409`/`500` rates on CloudWatch.

## 3. Rollback Procedure

1. Roll back the ECS service to the previous immutable image digest (`v1`).
2. **Do not** run destructive down-migrations (`DROP COLUMN` / `DROP TABLE`) during an incident rollback — keeping `V3`/`V4` in place preserves audit history, idempotency records, and lets `v1` continue operating cleanly on default column values.
3. If a `v2` hotfix is later rolled forward, Flyway sees `V3`/`V4` already applied and skips them automatically.

## 4. Graceful Shutdown & Readiness Draining

- `server.shutdown: graceful` and `spring.lifecycle.timeout-per-shutdown-phase: 20s` stop accepting new HTTP requests and drain in-flight checkout/admin requests cleanly before closing HikariCP and Lettuce connections.
- `/actuator/health/readiness` includes `readinessState` and `db` (excluding Redis so a transient cache hiccup degrades gracefully to MySQL instead of triggering a restart loop).
- During shutdown, Spring flips `readinessState` to `REFUSING_TRAFFIC` (`/actuator/health/readiness` returns HTTP `503`) while `/actuator/health/liveness` stays `200 UP` during the drain phase.
- Align orchestrator stop timeout (`ECS stopTimeout >= 30s`, `ALB deregistration_delay >= 20s`) above the `20s` Spring shutdown phase.
