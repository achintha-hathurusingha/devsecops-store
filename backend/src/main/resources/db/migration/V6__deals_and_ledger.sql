-- Expand-only migration (rolling-deployment safe):
-- Adds deals, their history and payments, and the double-entry ledger.
-- The only change to an existing table is a new column with a default.

-- Kept apart from listings.status, because an older app version still running during a deployment
-- cannot read a status it does not know.
ALTER TABLE listings
    ADD COLUMN sale_state VARCHAR(20) NOT NULL DEFAULT 'FOR_SALE',
    ADD CONSTRAINT chk_listings_sale_state CHECK (sale_state IN ('FOR_SALE', 'RESERVED', 'SOLD'));

CREATE TABLE deals (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    listing_id BIGINT NOT NULL,
    buyer_id BIGINT NOT NULL,
    seller_id BIGINT NOT NULL,
    idempotency_key VARCHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL,
    -- Copied when the deal starts, so later changes cannot alter what was agreed.
    title VARCHAR(120) NOT NULL,
    price_lkr DECIMAL(12, 2) NOT NULL,
    commission_lkr DECIMAL(12, 2) NOT NULL,
    delivery_address VARCHAR(500) NOT NULL,
    carrier VARCHAR(80) NULL,
    tracking_number VARCHAR(80) NULL,
    -- When the current status runs out. NULL when nothing happens by itself.
    deadline_at TIMESTAMP NULL,
    -- Holds the listing until the deal falls through, so the unique key below lets the database itself
    -- refuse a second deal for one item. NULLs never collide.
    held_listing_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN status NOT IN ('EXPIRED', 'REFUNDED') THEN listing_id END
    ) VIRTUAL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_deals_held_listing UNIQUE (held_listing_id),
    CONSTRAINT uk_deals_buyer_key UNIQUE (buyer_id, idempotency_key),
    CONSTRAINT fk_deals_listing FOREIGN KEY (listing_id) REFERENCES listings(id),
    CONSTRAINT fk_deals_buyer FOREIGN KEY (buyer_id) REFERENCES users(id),
    CONSTRAINT fk_deals_seller FOREIGN KEY (seller_id) REFERENCES seller_profiles(id),
    -- An unknown status would keep the listing held for ever.
    CONSTRAINT chk_deals_status CHECK (status IN (
        'RESERVED', 'EXPIRED', 'FUNDED', 'SHIPPED', 'DELIVERED', 'DISPUTED', 'COMPLETED',
        'REFUND_PENDING', 'REFUNDED'
    )),
    CONSTRAINT chk_deals_money CHECK (price_lkr > 0 AND commission_lkr >= 0 AND commission_lkr < price_lkr)
);

CREATE INDEX idx_deals_buyer ON deals (buyer_id, id);
CREATE INDEX idx_deals_seller ON deals (seller_id, id);
CREATE INDEX idx_deals_status_deadline ON deals (status, deadline_at, id);

CREATE TABLE deal_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    deal_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    actor VARCHAR(20) NOT NULL,
    actor_user_id BIGINT NULL,
    note VARCHAR(500) NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT fk_deal_events_deal FOREIGN KEY (deal_id) REFERENCES deals(id),
    CONSTRAINT fk_deal_events_user FOREIGN KEY (actor_user_id) REFERENCES users(id),
    CONSTRAINT chk_deal_events_actor CHECK (actor IN ('BUYER', 'SELLER', 'MODERATOR', 'SYSTEM'))
);

-- One row for every payment received, including late and repeated ones that must go back.
CREATE TABLE deal_payments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    deal_id BIGINT NOT NULL,
    gateway_reference VARCHAR(100) NOT NULL,
    amount_lkr DECIMAL(12, 2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    refunded_at TIMESTAMP NULL,
    CONSTRAINT uk_deal_payments_reference UNIQUE (gateway_reference),
    CONSTRAINT fk_deal_payments_deal FOREIGN KEY (deal_id) REFERENCES deals(id),
    CONSTRAINT chk_deal_payments_status CHECK (status IN ('RECEIVED', 'REFUND_PENDING', 'REFUNDED')),
    CONSTRAINT chk_deal_payments_amount CHECK (amount_lkr > 0)
);

CREATE INDEX idx_deal_payments_status ON deal_payments (status, id);

-- The ledger. Rows are only ever added. A mistake is fixed with a reversing transaction.
CREATE TABLE ledger_accounts (
    code VARCHAR(40) PRIMARY KEY,
    name VARCHAR(80) NOT NULL,
    normal_side VARCHAR(6) NOT NULL,
    CONSTRAINT chk_ledger_accounts_side CHECK (normal_side IN ('DEBIT', 'CREDIT'))
);

INSERT INTO ledger_accounts (code, name, normal_side) VALUES
    ('DUE_FROM_GATEWAY', 'Due from the payment provider', 'DEBIT'),
    ('HELD_FOR_BUYERS', 'Held for buyers', 'CREDIT'),
    ('OWED_TO_SELLERS', 'Owed to sellers', 'CREDIT'),
    ('COMMISSION', 'Commission earned', 'CREDIT');

CREATE TABLE ledger_transactions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    -- Such as "deal:42:release", so a retry cannot post the same event twice.
    business_key VARCHAR(100) NOT NULL,
    deal_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_ledger_transactions_key UNIQUE (business_key),
    CONSTRAINT fk_ledger_transactions_deal FOREIGN KEY (deal_id) REFERENCES deals(id)
);

CREATE TABLE ledger_entries (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id BIGINT NOT NULL,
    account_code VARCHAR(40) NOT NULL,
    -- Set on money owed to a seller, so each seller's balance can be added up.
    seller_id BIGINT NULL,
    side VARCHAR(6) NOT NULL,
    amount_lkr DECIMAL(14, 2) NOT NULL,
    CONSTRAINT fk_ledger_entries_transaction FOREIGN KEY (transaction_id) REFERENCES ledger_transactions(id),
    CONSTRAINT fk_ledger_entries_account FOREIGN KEY (account_code) REFERENCES ledger_accounts(code),
    CONSTRAINT fk_ledger_entries_seller FOREIGN KEY (seller_id) REFERENCES seller_profiles(id),
    CONSTRAINT chk_ledger_entries_side CHECK (side IN ('DEBIT', 'CREDIT')),
    CONSTRAINT chk_ledger_entries_amount CHECK (amount_lkr > 0),
    CONSTRAINT chk_ledger_entries_seller CHECK ((account_code = 'OWED_TO_SELLERS') = (seller_id IS NOT NULL))
);
