package com.devops.store.catalog;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

import com.devops.store.admin.AdminAuditService;
import com.devops.store.common.BadRequestException;
import com.devops.store.common.ConflictException;
import com.devops.store.common.PagedResponse;
import com.devops.store.common.ResourceNotFoundException;
import com.devops.store.config.CacheRecoveryCoordinator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CatalogService {

    public static final int DEFAULT_PAGE_SIZE = 8;
    public static final int MAX_PAGE_SIZE = 50;
    public static final String DEFAULT_SORT = "featured";

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final CacheRecoveryCoordinator cacheRecoveryCoordinator;
    private final AdminAuditService adminAuditService;
    private final int lowStockThreshold;

    @Autowired
    public CatalogService(
            CategoryRepository categoryRepository,
            ProductRepository productRepository,
            @Autowired(required = false) CacheRecoveryCoordinator cacheRecoveryCoordinator,
            @Autowired(required = false) AdminAuditService adminAuditService,
            @Value("${app.catalog.low-stock-threshold:5}") int lowStockThreshold
    ) {
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
        this.cacheRecoveryCoordinator = cacheRecoveryCoordinator;
        this.adminAuditService = adminAuditService;
        this.lowStockThreshold = lowStockThreshold;
    }

    public CatalogService(
            CategoryRepository categoryRepository,
            ProductRepository productRepository,
            CacheRecoveryCoordinator cacheRecoveryCoordinator,
            int lowStockThreshold
    ) {
        this(categoryRepository, productRepository, cacheRecoveryCoordinator, null, lowStockThreshold);
    }

    public CatalogService(CategoryRepository categoryRepository, ProductRepository productRepository) {
        this(categoryRepository, productRepository, null, null, CatalogDtos.DEFAULT_LOW_STOCK_THRESHOLD);
    }

    @Cacheable(value = "categories", key = "'all'")
    public List<CatalogDtos.CategoryResponse> listCategories() {
        recoverCacheIfNeeded();
        return categoryRepository.findAll(Sort.by("name")).stream()
                .map(CatalogDtos.CategoryResponse::from)
                .toList();
    }

    public List<CatalogDtos.ProductResponse> searchProducts(
            String categorySlug,
            String query,
            BigDecimal minPrice,
            BigDecimal maxPrice
    ) {
        return searchProducts(categorySlug, query, minPrice, maxPrice, null, null, null);
    }

    public List<CatalogDtos.ProductResponse> searchProducts(
            String categorySlug,
            String query,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            Boolean featured,
            Boolean inStock,
            String sortParam
    ) {
        String normalizedCategory = normalizeBlank(categorySlug);
        String normalizedQuery = normalizeBlank(query);
        validatePriceRange(minPrice, maxPrice);
        String canonicalSort = normalizeSortKey(sortParam);
        Sort sort = resolveSort(canonicalSort);

        return productRepository.searchActive(
                        normalizedCategory, normalizedQuery, minPrice, maxPrice, featured, inStock, sort
                ).stream()
                .map(this::toResponse)
                .toList();
    }

    public PagedResponse<CatalogDtos.ProductResponse> searchProductsPaged(
            String categorySlug,
            String query,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            Boolean featured,
            Boolean inStock,
            String sortParam,
            int page,
            int size
    ) {
        if (page < 0) {
            throw new BadRequestException("Page index must be 0 or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        String normalizedCategory = normalizeBlank(categorySlug);
        String normalizedQuery = normalizeBlank(query);
        validatePriceRange(minPrice, maxPrice);
        String canonicalSort = normalizeSortKey(sortParam);
        Pageable pageable = PageRequest.of(page, size, resolveSort(canonicalSort));

        Page<CatalogDtos.ProductResponse> result = productRepository.searchActivePaged(
                        normalizedCategory, normalizedQuery, minPrice, maxPrice, featured, inStock, pageable
                )
                .map(this::toResponse);
        return PagedResponse.from(result, canonicalSort);
    }

    public List<CatalogDtos.ProductResponse> listAllForAdmin() {
        return productRepository.findAll(Sort.by("id")).stream()
                .map(this::toResponse)
                .toList();
    }

    @Cacheable(value = "products", key = "#id")
    public CatalogDtos.ProductResponse getProduct(Long id) {
        recoverCacheIfNeeded();
        Product product = productRepository.findById(id)
                .filter(Product::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
        return toResponse(product);
    }

    @Transactional
    @CacheEvict(value = "products", allEntries = true)
    public CatalogDtos.ProductResponse createProduct(CatalogDtos.ProductUpsertRequest request) {
        if (productRepository.existsBySkuIgnoreCase(request.sku().trim())) {
            throw new ConflictException("SKU already exists: " + request.sku());
        }
        Category category = categoryRepository.findById(request.categoryId())
                .orElseThrow(() -> new ResourceNotFoundException("Category not found: " + request.categoryId()));

        Product product = new Product();
        applyFields(product, request, category);
        product.setFeatured(Boolean.TRUE.equals(request.featured()));
        Product saved = productRepository.save(product);
        recordAudit("PRODUCT_CREATED", saved.getId(),
                "sku=" + saved.getSku() + " active=" + saved.isActive()
                        + " featured=" + saved.isFeatured() + " stock=" + saved.getStockQuantity());
        return toResponse(saved);
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = "products", key = "#id"),
            @CacheEvict(value = "categories", allEntries = true)
    })
    public CatalogDtos.ProductResponse updateProduct(Long id, CatalogDtos.ProductUpsertRequest request) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
        Category category = categoryRepository.findById(request.categoryId())
                .orElseThrow(() -> new ResourceNotFoundException("Category not found: " + request.categoryId()));

        applyFields(product, request, category);
        // Preserve existing featured flag when omitted on update
        if (request.featured() != null) {
            product.setFeatured(request.featured());
        }
        Product saved = productRepository.save(product);
        recordAudit("PRODUCT_UPDATED", saved.getId(),
                "sku=" + saved.getSku() + " active=" + saved.isActive()
                        + " featured=" + saved.isFeatured() + " stock=" + saved.getStockQuantity());
        return toResponse(saved);
    }

    @Transactional
    @CacheEvict(value = "products", key = "#id")
    public CatalogDtos.ProductResponse updateStock(Long id, int stockQuantity) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
        int previous = product.getStockQuantity();
        product.setStockQuantity(stockQuantity);
        Product saved = productRepository.save(product);
        recordAudit("PRODUCT_STOCK_UPDATED", saved.getId(),
                "sku=" + saved.getSku() + " stock=" + previous + "->" + stockQuantity);
        return toResponse(saved);
    }

    @Transactional
    @CacheEvict(value = "products", key = "#id")
    public CatalogDtos.ProductResponse updateFeatured(Long id, boolean featured) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + id));
        boolean previous = product.isFeatured();
        product.setFeatured(featured);
        Product saved = productRepository.save(product);
        recordAudit("PRODUCT_FEATURED_TOGGLED", saved.getId(),
                "sku=" + saved.getSku() + " featured=" + previous + "->" + featured);
        return toResponse(saved);
    }

    private void recordAudit(String action, Long productId, String details) {
        if (adminAuditService != null) {
            adminAuditService.record(action, "PRODUCT", productId, details);
        }
    }

    static String normalizeSortKey(String sortParam) {
        if (sortParam == null || sortParam.isBlank()) {
            return DEFAULT_SORT;
        }
        return sortParam.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Allowlisted sort mapping with a unique id tie-breaker on every mode so pagination
     * stays deterministic across replicas and repeated queries.
     */
    static Sort resolveSort(String canonicalSort) {
        return switch (canonicalSort) {
            case "featured" -> Sort.by(Sort.Order.desc("featured"), Sort.Order.asc("id"));
            case "price_asc" -> Sort.by(Sort.Order.asc("price"), Sort.Order.asc("id"));
            case "price_desc" -> Sort.by(Sort.Order.desc("price"), Sort.Order.asc("id"));
            case "name_asc" -> Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"));
            case "newest" -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            default -> throw new BadRequestException("Unsupported sort option: " + canonicalSort);
        };
    }

    private void validatePriceRange(BigDecimal minPrice, BigDecimal maxPrice) {
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new BadRequestException("minPrice cannot be greater than maxPrice");
        }
    }

    private void applyFields(Product product, CatalogDtos.ProductUpsertRequest request, Category category) {
        product.setSku(request.sku().trim().toUpperCase(Locale.ROOT));
        product.setName(request.name().trim());
        product.setDescription(request.description().trim());
        product.setPrice(request.price());
        product.setStockQuantity(request.stockQuantity());
        product.setImageUrl(request.imageUrl());
        product.setActive(request.active());
        product.setCategory(category);
    }

    private CatalogDtos.ProductResponse toResponse(Product product) {
        return CatalogDtos.ProductResponse.from(product, lowStockThreshold);
    }

    private void recoverCacheIfNeeded() {
        if (cacheRecoveryCoordinator != null) {
            cacheRecoveryCoordinator.recoverIfNeeded();
        }
    }

    private String normalizeBlank(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
