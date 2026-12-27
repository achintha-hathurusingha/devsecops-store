package com.devops.store.cart;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public final class CartDtos {

    private CartDtos() {}

    public record AddCartItemRequest(
            @NotNull Long productId,
            @Min(1) int quantity
    ) {}

    public record UpdateCartItemRequest(
            @Min(1) int quantity
    ) {}

    public record CartItemResponse(
            Long id,
            Long productId,
            String sku,
            String productName,
            String imageUrl,
            BigDecimal unitPrice,
            int quantity,
            int availableStock,
            BigDecimal lineTotal
    ) {
        public static CartItemResponse from(CartItem item) {
            BigDecimal unit = item.getProduct().getPrice();
            BigDecimal total = unit.multiply(BigDecimal.valueOf(item.getQuantity()));
            return new CartItemResponse(
                    item.getId(),
                    item.getProduct().getId(),
                    item.getProduct().getSku(),
                    item.getProduct().getName(),
                    item.getProduct().getImageUrl(),
                    unit,
                    item.getQuantity(),
                    item.getProduct().getStockQuantity(),
                    total
            );
        }
    }

    public record CartResponse(
            List<CartItemResponse> items,
            int totalItems,
            BigDecimal subtotal,
            String cartSignature
    ) {
        public CartResponse(List<CartItemResponse> items, int totalItems, BigDecimal subtotal) {
            this(items, totalItems, subtotal, "");
        }
    }
}
