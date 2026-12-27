-- Expand-only migration (rolling-deployment safe):
-- Adds featured flag, optimistic-locking version column, non-negative stock CHECK
-- constraint (validated by MySQL 8.4 against existing rows), and catalog query indexes.
-- Note: MySQL 8.4 rejects adding chk_products_stock_non_negative if any existing row
-- has stock_quantity < 0. Run a pre-flight check before deploying to an existing DB:
--   SELECT id, sku, stock_quantity FROM products WHERE stock_quantity < 0;

ALTER TABLE products
    ADD COLUMN featured BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_products_stock_non_negative CHECK (stock_quantity >= 0);

CREATE INDEX idx_products_active_featured ON products (active, featured, id);
CREATE INDEX idx_products_active_price ON products (active, price, id);

UPDATE products
SET featured = TRUE
WHERE sku IN ('HW-K8S-NODE', 'DEV-MECH-75', 'SEC-FIDO2-KEY')
  AND featured = FALSE;
