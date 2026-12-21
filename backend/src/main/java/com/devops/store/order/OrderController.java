package com.devops.store.order;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders", description = "Checkout, idempotency, order history, and order tracking")
public class OrderController {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String IDEMPOTENCY_REPLAYED_HEADER = "Idempotency-Replayed";

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping("/checkout")
    @Operation(summary = "Convert current shopping cart into a paid order (supports optional Idempotency-Key)")
    public ResponseEntity<OrderDtos.OrderResponse> checkout(
            Authentication auth,
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody OrderDtos.CheckoutRequest request
    ) {
        CheckoutResult result = orderService.checkout(auth.getName(), request, idempotencyKey);
        if (result.replayed()) {
            return ResponseEntity.ok()
                    .header(IDEMPOTENCY_REPLAYED_HEADER, "true")
                    .body(result.order());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result.order());
    }

    @GetMapping
    @Operation(summary = "List authenticated customer's order history")
    public ResponseEntity<List<OrderDtos.OrderResponse>> myOrders(Authentication auth) {
        return ResponseEntity.ok(orderService.listMyOrders(auth.getName()));
    }

    @GetMapping("/track/{orderNumber}")
    @Operation(summary = "Track an order by order number")
    public ResponseEntity<OrderDtos.OrderResponse> track(
            Authentication auth,
            @PathVariable String orderNumber
    ) {
        return ResponseEntity.ok(orderService.trackOrder(auth.getName(), orderNumber));
    }
}
