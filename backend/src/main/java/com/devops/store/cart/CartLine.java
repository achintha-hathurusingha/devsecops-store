package com.devops.store.cart;

/**
 * Product id and quantity of one cart row, read without loading the {@code Product} entity.
 */
public record CartLine(Long productId, int quantity) {}
