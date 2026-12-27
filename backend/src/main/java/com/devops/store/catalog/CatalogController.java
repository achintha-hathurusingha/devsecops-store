package com.devops.store.catalog;

import java.math.BigDecimal;
import java.util.List;

import com.devops.store.common.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Catalog", description = "Public product catalogue, categories, search, sorting, and pagination")
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping("/categories")
    @Operation(summary = "List all product categories (cached in Redis)")
    public ResponseEntity<List<CatalogDtos.CategoryResponse>> categories() {
        return ResponseEntity.ok(catalogService.listCategories());
    }

    @GetMapping("/products")
    @Operation(summary = "Search, filter, and sort active products (backward-compatible array response)")
    public ResponseEntity<List<CatalogDtos.ProductResponse>> products(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) Boolean featured,
            @RequestParam(required = false) Boolean inStock,
            @RequestParam(required = false) String sort
    ) {
        return ResponseEntity.ok(catalogService.searchProducts(
                category, q, minPrice, maxPrice, featured, inStock, sort
        ));
    }

    @GetMapping("/products/search")
    @Operation(summary = "Search, filter, sort, and paginate active products with deterministic ordering")
    public ResponseEntity<PagedResponse<CatalogDtos.ProductResponse>> searchProducts(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) Boolean featured,
            @RequestParam(required = false) Boolean inStock,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "8") int size
    ) {
        return ResponseEntity.ok(catalogService.searchProductsPaged(
                category, q, minPrice, maxPrice, featured, inStock, sort, page, size
        ));
    }

    @GetMapping("/products/{id}")
    @Operation(summary = "Get product details by ID (cached in Redis)")
    public ResponseEntity<CatalogDtos.ProductResponse> product(@PathVariable Long id) {
        return ResponseEntity.ok(catalogService.getProduct(id));
    }
}
