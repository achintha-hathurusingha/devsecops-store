-- Expand-only migration (rolling-deployment safe):
-- Lets a seller say what the same item costs new, so buyers can see how much they save.
-- Optional: existing listings stay NULL, and older app versions ignore the column.
-- There is deliberately no rule that it must exceed price_lkr. An older version can raise the price
-- without knowing this column, and that must not fail. The app checks it, and shows no saving otherwise.
ALTER TABLE listings
    ADD COLUMN new_price_lkr DECIMAL(12, 2) NULL,
    ADD CONSTRAINT chk_listings_new_price CHECK (new_price_lkr > 0);
