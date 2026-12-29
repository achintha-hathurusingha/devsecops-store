package com.devops.store.listing;

/** Whether an item can still be bought. Separate from {@link ListingStatus}, which the seller controls. */
public enum SaleState {
    FOR_SALE,
    RESERVED,
    SOLD
}
