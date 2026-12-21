-- Expand-only migration (rolling-deployment safe):
-- Creates dedicated tables for checkout idempotency reservations and persistent admin audit logs
-- without altering existing orders, order_items, cart_items, or users tables.

CREATE TABLE checkout_idempotency (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    shipping_hash CHAR(64) NOT NULL,
    intent_hash CHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL,
    order_id BIGINT NULL,
    expires_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_checkout_idempotency_user_key UNIQUE (user_id, idempotency_key),
    CONSTRAINT fk_checkout_idempotency_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_checkout_idempotency_order FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE SET NULL
);

CREATE INDEX idx_checkout_idempotency_expires ON checkout_idempotency (expires_at);

CREATE TABLE admin_audit_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    actor_email VARCHAR(150) NOT NULL,
    action VARCHAR(64) NOT NULL,
    entity_type VARCHAR(40) NOT NULL,
    entity_id BIGINT NOT NULL,
    correlation_id VARCHAR(64),
    details VARCHAR(500) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_admin_audit_created_at ON admin_audit_logs (created_at, id);
CREATE INDEX idx_admin_audit_entity ON admin_audit_logs (entity_type, entity_id);
