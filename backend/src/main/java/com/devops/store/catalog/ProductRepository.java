package com.devops.store.catalog;

import java.math.BigDecimal;
import java.util.List;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, Long> {

    boolean existsBySkuIgnoreCase(String sku);

    String ACTIVE_FILTER_JPQL = """
            FROM Product p
            WHERE p.active = true
              AND (:categorySlug IS NULL OR p.category.slug = :categorySlug)
              AND (:query IS NULL OR LOWER(p.name) LIKE LOWER(CONCAT('%', :query, '%'))
                   OR LOWER(p.description) LIKE LOWER(CONCAT('%', :query, '%'))
                   OR LOWER(p.sku) LIKE LOWER(CONCAT('%', :query, '%')))
              AND (:minPrice IS NULL OR p.price >= :minPrice)
              AND (:maxPrice IS NULL OR p.price <= :maxPrice)
              AND (:featured IS NULL OR p.featured = :featured)
              AND (:inStock IS NULL OR (:inStock = true AND p.stockQuantity > 0)
                   OR (:inStock = false AND p.stockQuantity = 0))
            """;

    @Query("SELECT p " + ACTIVE_FILTER_JPQL)
    List<Product> searchActive(
            @Param("categorySlug") String categorySlug,
            @Param("query") String query,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("featured") Boolean featured,
            @Param("inStock") Boolean inStock,
            Sort sort
    );

    @Query(value = "SELECT p " + ACTIVE_FILTER_JPQL, countQuery = "SELECT COUNT(p) " + ACTIVE_FILTER_JPQL)
    Page<Product> searchActivePaged(
            @Param("categorySlug") String categorySlug,
            @Param("query") String query,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("featured") Boolean featured,
            @Param("inStock") Boolean inStock,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Product p WHERE p.id IN :ids ORDER BY p.id ASC")
    List<Product> findAllByIdInForUpdate(@Param("ids") List<Long> ids);

    long countByStockQuantityLessThanEqual(int threshold);
}
