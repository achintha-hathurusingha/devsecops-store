package com.devops.store.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class OrderDtos {

    private OrderDtos() {}

    public record CheckoutRequest(
            @NotBlank(message = "Shipping address is required")
            @Size(min = 5, max = 500)
            String shippingAddress,
            @Size(max = 64)
            String cartSignature
    ) {
        public CheckoutRequest(String shippingAddress) {
            this(shippingAddress, null);
        }
    }

    public record UpdateStatusRequest(
            @NotNull OrderStatus status,
            @Size(max = 80) String trackingNumber
    ) {}

    public record OrderItemResponse(
            Long productId,
            String productName,
            BigDecimal unitPrice,
            int quantity,
            BigDecimal lineTotal
    ) {
        public static OrderItemResponse from(OrderItem item) {
            return new OrderItemResponse(
                    item.getProduct().getId(),
                    item.getProductName(),
                    item.getUnitPrice(),
                    item.getQuantity(),
                    item.getLineTotal()
            );
        }
    }

    public record OrderResponse(
            Long id,
            String orderNumber,
            String customerEmail,
            OrderStatus status,
            BigDecimal totalAmount,
            String shippingAddress,
            String trackingNumber,
            Instant createdAt,
            Instant updatedAt,
            List<OrderItemResponse> items
    ) {
        public static OrderResponse from(Order order) {
            return new OrderResponse(
                    order.getId(),
                    order.getOrderNumber(),
                    order.getUser().getEmail(),
                    order.getStatus(),
                    order.getTotalAmount(),
                    order.getShippingAddress(),
                    order.getTrackingNumber(),
                    order.getCreatedAt(),
                    order.getUpdatedAt(),
                    order.getItems().stream().map(OrderItemResponse::from).toList()
            );
        }
    }
}
