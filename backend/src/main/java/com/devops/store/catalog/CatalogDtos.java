package com.devops.store.catalog;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class CatalogDtos {

    public static final int DEFAULT_LOW_STOCK_THRESHOLD = 5;

    private CatalogDtos() {}

    public record CategoryResponse(
            Long id,
            String name,
            String slug,
            String description
    ) {
        public static CategoryResponse from(Category c) {
            return new CategoryResponse(c.getId(), c.getName(), c.getSlug(), c.getDescription());
        }
    }

    public record ProductResponse(
            Long id,
            String sku,
            String name,
            String description,
            BigDecimal price,
            int stockQuantity,
            String imageUrl,
            boolean active,
            boolean featured,
            boolean lowStock,
            Long categoryId,
            String categoryName,
            String categorySlug
    ) {
        public static ProductResponse from(Product p) {
            return from(p, DEFAULT_LOW_STOCK_THRESHOLD);
        }

        public static ProductResponse from(Product p, int lowStockThreshold) {
            boolean lowStock = p.getStockQuantity() > 0 && p.getStockQuantity() <= lowStockThreshold;
            return new ProductResponse(
                    p.getId(),
                    p.getSku(),
                    p.getName(),
                    p.getDescription(),
                    p.getPrice(),
                    p.getStockQuantity(),
                    p.getImageUrl(),
                    p.isActive(),
                    p.isFeatured(),
                    lowStock,
                    p.getCategory().getId(),
                    p.getCategory().getName(),
                    p.getCategory().getSlug()
            );
        }
    }

    public record ProductUpsertRequest(
            @NotBlank @Size(max = 64) String sku,
            @NotBlank @Size(max = 160) String name,
            @NotBlank String description,
            @NotNull @DecimalMin("0.01") BigDecimal price,
            @Min(0) int stockQuantity,
            @Size(max = 500) String imageUrl,
            boolean active,
            @NotNull Long categoryId,
            Boolean featured
    ) {
        public ProductUpsertRequest(
                String sku,
                String name,
                String description,
                BigDecimal price,
                int stockQuantity,
                String imageUrl,
                boolean active,
                Long categoryId
        ) {
            this(sku, name, description, price, stockQuantity, imageUrl, active, categoryId, null);
        }
    }

    public record StockUpdateRequest(
            @Min(0) int stockQuantity
    ) {}

    public record FeaturedUpdateRequest(
            @NotNull Boolean featured
    ) {}
}
