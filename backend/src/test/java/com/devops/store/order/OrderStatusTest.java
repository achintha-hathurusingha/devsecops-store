package com.devops.store.order;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @Test
    void onlyForwardMovesAndPreShipmentCancellationAreAllowed() {
        Map<OrderStatus, Set<OrderStatus>> allowed = Map.of(
                OrderStatus.PLACED, EnumSet.of(OrderStatus.PAID, OrderStatus.CANCELLED),
                OrderStatus.PAID, EnumSet.of(OrderStatus.PROCESSING, OrderStatus.SHIPPED, OrderStatus.CANCELLED),
                OrderStatus.PROCESSING, EnumSet.of(OrderStatus.SHIPPED, OrderStatus.CANCELLED),
                OrderStatus.SHIPPED, EnumSet.of(OrderStatus.DELIVERED),
                OrderStatus.DELIVERED, EnumSet.noneOf(OrderStatus.class),
                OrderStatus.CANCELLED, EnumSet.noneOf(OrderStatus.class)
        );
        for (OrderStatus from : OrderStatus.values()) {
            for (OrderStatus to : OrderStatus.values()) {
                assertThat(from.canTransitionTo(to))
                        .as("%s -> %s", from, to)
                        .isEqualTo(from == to || allowed.get(from).contains(to));
            }
        }
    }
}
