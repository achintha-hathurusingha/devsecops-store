package com.devops.store.admin;

import java.util.List;

import com.devops.store.catalog.CatalogDtos;
import com.devops.store.catalog.CatalogService;
import com.devops.store.common.PagedResponse;
import com.devops.store.order.OrderDtos;
import com.devops.store.order.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin", description = "Administrator inventory, order, and audit log management")
public class AdminController {

    private final CatalogService catalogService;
    private final OrderService orderService;
    private final AdminAuditService adminAuditService;

    @Autowired
    public AdminController(
            CatalogService catalogService,
            OrderService orderService,
            AdminAuditService adminAuditService
    ) {
        this.catalogService = catalogService;
        this.orderService = orderService;
        this.adminAuditService = adminAuditService;
    }

    public AdminController(CatalogService catalogService, OrderService orderService) {
        this(catalogService, orderService, null);
    }

    @GetMapping("/products")
    @Operation(summary = "List all products including inactive items")
    public ResponseEntity<List<CatalogDtos.ProductResponse>> listAllProducts() {
        return ResponseEntity.ok(catalogService.listAllForAdmin());
    }

    @PostMapping("/products")
    @Operation(summary = "Create a new product")
    public ResponseEntity<CatalogDtos.ProductResponse> createProduct(
            @Valid @RequestBody CatalogDtos.ProductUpsertRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createProduct(request));
    }

    @PutMapping("/products/{id}")
    @Operation(summary = "Update an existing product")
    public ResponseEntity<CatalogDtos.ProductResponse> updateProduct(
            @PathVariable Long id,
            @Valid @RequestBody CatalogDtos.ProductUpsertRequest request
    ) {
        return ResponseEntity.ok(catalogService.updateProduct(id, request));
    }

    @PatchMapping("/products/{id}/stock")
    @Operation(summary = "Update product stock quantity")
    public ResponseEntity<CatalogDtos.ProductResponse> updateStock(
            @PathVariable Long id,
            @Valid @RequestBody CatalogDtos.StockUpdateRequest request
    ) {
        return ResponseEntity.ok(catalogService.updateStock(id, request.stockQuantity()));
    }

    @PatchMapping("/products/{id}/featured")
    @Operation(summary = "Toggle product featured flag")
    public ResponseEntity<CatalogDtos.ProductResponse> updateFeatured(
            @PathVariable Long id,
            @Valid @RequestBody CatalogDtos.FeaturedUpdateRequest request
    ) {
        return ResponseEntity.ok(catalogService.updateFeatured(id, request.featured()));
    }

    @GetMapping("/orders")
    @Operation(summary = "List all customer orders")
    public ResponseEntity<List<OrderDtos.OrderResponse>> listAllOrders() {
        return ResponseEntity.ok(orderService.listAllOrders());
    }

    @PatchMapping("/orders/{id}/status")
    @Operation(summary = "Update order status and optional tracking number")
    public ResponseEntity<OrderDtos.OrderResponse> updateOrderStatus(
            @PathVariable Long id,
            @Valid @RequestBody OrderDtos.UpdateStatusRequest request
    ) {
        return ResponseEntity.ok(orderService.updateStatus(id, request));
    }

    @GetMapping("/audit-logs")
    @Operation(summary = "List paginated admin mutation audit logs")
    public ResponseEntity<PagedResponse<AdminDtos.AuditLogResponse>> listAuditLogs(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entityType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(adminAuditService.listAuditLogs(action, entityType, page, size));
    }
}
