package com.devops.store.order;

public record CheckoutResult(
        OrderDtos.OrderResponse order,
        boolean replayed
) {}
