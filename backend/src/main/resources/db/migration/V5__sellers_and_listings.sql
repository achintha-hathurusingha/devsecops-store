-- Expand-only migration (rolling-deployment safe):
-- Creates the marketplace tables for seller profiles, listings and listing photos
-- without altering any existing table.

-- One profile per account. Holds made-up details only, never identity documents.
CREATE TABLE seller_profiles (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    display_name VARCHAR(80) NOT NULL,
    district VARCHAR(30) NOT NULL,
    phone VARCHAR(20) NOT NULL,
    bio VARCHAR(500) NOT NULL,
    status VARCHAR(20) NOT NULL,
    rejection_reason VARCHAR(300) NULL,
    submitted_at TIMESTAMP NOT NULL,
    decided_at TIMESTAMP NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_seller_profiles_user UNIQUE (user_id),
    CONSTRAINT fk_seller_profiles_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT chk_seller_profiles_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'))
);

CREATE INDEX idx_seller_profiles_status_submitted ON seller_profiles (status, submitted_at, id);

CREATE TABLE listings (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    seller_id BIGINT NOT NULL,
    device_type VARCHAR(20) NOT NULL,
    title VARCHAR(120) NOT NULL,
    brand VARCHAR(60) NOT NULL,
    model VARCHAR(80) NOT NULL,
    description TEXT NOT NULL,
    item_condition VARCHAR(20) NOT NULL,
    storage_gb INT NOT NULL,
    battery_health INT NULL,
    imei VARCHAR(15) NULL,
    price_lkr DECIMAL(12, 2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    -- Holds the IMEI only while the listing is active, so the unique key below blocks two active
    -- listings of one phone but lets a paused one keep its number. NULLs never collide.
    active_imei VARCHAR(15) GENERATED ALWAYS AS (CASE WHEN status = 'ACTIVE' THEN imei END) VIRTUAL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_listings_active_imei UNIQUE (active_imei),
    CONSTRAINT fk_listings_seller FOREIGN KEY (seller_id) REFERENCES seller_profiles(id),
    CONSTRAINT chk_listings_device_imei CHECK (
        (device_type = 'PHONE' AND imei IS NOT NULL) OR (device_type = 'LAPTOP' AND imei IS NULL)
    ),
    CONSTRAINT chk_listings_imei_format CHECK (imei REGEXP '^[0-9]{15}$'),
    -- An unknown status would leave active_imei empty and quietly switch off the duplicate check.
    CONSTRAINT chk_listings_status CHECK (status IN ('ACTIVE', 'PAUSED')),
    CONSTRAINT chk_listings_storage CHECK (storage_gb > 0),
    CONSTRAINT chk_listings_battery CHECK (battery_health BETWEEN 1 AND 100),
    CONSTRAINT chk_listings_price CHECK (price_lkr > 0)
);

CREATE INDEX idx_listings_seller ON listings (seller_id, id);
CREATE INDEX idx_listings_status_created ON listings (status, created_at, id);
CREATE INDEX idx_listings_status_price ON listings (status, price_lkr, id);

-- Slots 0 to 4 with a unique key mean the database itself allows at most five photos per listing.
CREATE TABLE listing_photos (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    listing_id BIGINT NOT NULL,
    slot INT NOT NULL,
    content_type VARCHAR(20) NOT NULL,
    byte_size INT NOT NULL,
    data MEDIUMBLOB NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_listing_photos_slot UNIQUE (listing_id, slot),
    CONSTRAINT fk_listing_photos_listing FOREIGN KEY (listing_id) REFERENCES listings(id) ON DELETE CASCADE,
    CONSTRAINT chk_listing_photos_slot CHECK (slot BETWEEN 0 AND 4),
    CONSTRAINT chk_listing_photos_type CHECK (content_type IN ('image/jpeg', 'image/png')),
    CONSTRAINT chk_listing_photos_size CHECK (byte_size BETWEEN 1 AND 2097152 AND OCTET_LENGTH(data) = byte_size)
);
