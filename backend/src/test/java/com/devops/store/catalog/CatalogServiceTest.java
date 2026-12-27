package com.devops.store.catalog;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import com.devops.store.common.BadRequestException;
import com.devops.store.common.ConflictException;
import com.devops.store.common.PagedResponse;
import com.devops.store.common.ResourceNotFoundException;
import com.devops.store.config.CacheRecoveryCoordinator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CatalogServiceTest {

    @Mock
    private CategoryRepository categoryRepository;
    @Mock
    private ProductRepository productRepository;

    private CatalogService catalogService;
    private Category category;
    private Product product;

    @BeforeEach
    void setUp() {
        catalogService = new CatalogService(
                categoryRepository,
                productRepository,
                new CacheRecoveryCoordinator(new SimpleMeterRegistry(), 0L),
                5
        );

        category = new Category();
        ReflectionTestUtils.setField(category, "id", 1L);
        category.setName("Cloud Hardware");
        category.setSlug("cloud-hardware");
        category.setDescription("Homelab gear");

        product = new Product();
        ReflectionTestUtils.setField(product, "id", 10L);
        product.setSku("HW-NODE-1");
        product.setName("Mini K8s Node");
        product.setDescription("Compact node");
        product.setPrice(new BigDecimal("499.00"));
        product.setStockQuantity(4);
        product.setImageUrl("https://example.com/node.png");
        product.setActive(true);
        product.setFeatured(true);
        product.setCategory(category);
    }

    @Test
    void listCategoriesMapsSortedCategories() {
        when(categoryRepository.findAll(Sort.by("name"))).thenReturn(List.of(category));

        List<CatalogDtos.CategoryResponse> result = catalogService.listCategories();

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().slug()).isEqualTo("cloud-hardware");
    }

    @Test
    void searchProductsNormalizesBlankFiltersAndUsesDeterministicSort() {
        when(productRepository.searchActive(
                eq(null), eq("node"), eq(BigDecimal.TEN), eq(null), eq(true), eq(true), any(Sort.class)))
                .thenReturn(List.of(product));

        List<CatalogDtos.ProductResponse> result = catalogService.searchProducts(
                "   ", " node ", BigDecimal.TEN, null, true, true, "price_asc"
        );

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().sku()).isEqualTo("HW-NODE-1");
        assertThat(result.getFirst().featured()).isTrue();
        assertThat(result.getFirst().lowStock()).isTrue();

        ArgumentCaptor<Sort> sortCaptor = ArgumentCaptor.forClass(Sort.class);
        verify(productRepository).searchActive(
                eq(null), eq("node"), eq(BigDecimal.TEN), eq(null), eq(true), eq(true), sortCaptor.capture()
        );
        assertThat(sortCaptor.getValue().getOrderFor("price")).isNotNull();
        assertThat(sortCaptor.getValue().getOrderFor("id")).isNotNull();
    }

    @Test
    void searchProductsPagedReturnsDeterministicPageAndValidatesBoundsAndSort() {
        Pageable expected = PageRequest.of(0, 8, Sort.by(Sort.Order.desc("featured"), Sort.Order.asc("id")));
        when(productRepository.searchActivePaged(
                eq(null), eq(null), eq(null), eq(null), eq(null), eq(true), eq(expected)))
                .thenReturn(new PageImpl<>(List.of(product), expected, 1));

        PagedResponse<CatalogDtos.ProductResponse> page = catalogService.searchProductsPaged(
                null, null, null, null, null, true, null, 0, 8
        );

        assertThat(page.items()).hasSize(1);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.totalPages()).isEqualTo(1);
        assertThat(page.sort()).isEqualTo("featured");
        assertThat(page.hasNext()).isFalse();
        assertThat(page.hasPrevious()).isFalse();

        assertThatThrownBy(() -> catalogService.searchProductsPaged(null, null, null, null, null, null, "featured", -1, 8))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> catalogService.searchProductsPaged(null, null, null, null, null, null, "featured", 0, 0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> catalogService.searchProductsPaged(null, null, null, null, null, null, "featured", 0, 51))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> catalogService.searchProductsPaged(null, null, null, null, null, null, "drop table", 0, 8))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> catalogService.searchProductsPaged(
                null, null, BigDecimal.valueOf(50), BigDecimal.TEN, null, null, "featured", 0, 8))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void resolveSortSupportsAllAllowlistedModesWithUniqueTieBreakers() {
        assertThat(CatalogService.resolveSort("featured").getOrderFor("id")).isNotNull();
        assertThat(CatalogService.resolveSort("price_asc").getOrderFor("price").getDirection()).isEqualTo(Sort.Direction.ASC);
        assertThat(CatalogService.resolveSort("price_desc").getOrderFor("price").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(CatalogService.resolveSort("name_asc").getOrderFor("name").getDirection()).isEqualTo(Sort.Direction.ASC);
        assertThat(CatalogService.resolveSort("newest").getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(CatalogService.resolveSort("newest").getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void listAllForAdminReturnsAllProducts() {
        when(productRepository.findAll(Sort.by("id"))).thenReturn(List.of(product));

        assertThat(catalogService.listAllForAdmin()).hasSize(1);
    }

    @Test
    void getProductReturnsProductOrThrowsNotFound() {
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        assertThat(catalogService.getProduct(10L).name()).isEqualTo("Mini K8s Node");
        assertThatThrownBy(() -> catalogService.getProduct(99L))
                .isInstanceOf(ResourceNotFoundException.class);

        product.setActive(false);
        assertThatThrownBy(() -> catalogService.getProduct(10L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createProductDefaultsFeaturedToFalseWhenOmittedAndSavesNormalizedSku() {
        var req = new CatalogDtos.ProductUpsertRequest(
                " hw-new-01 ", "New Switch", "Managed switch",
                new BigDecimal("149.00"), 20, "https://img", true, 1L
        );
        when(productRepository.existsBySkuIgnoreCase("hw-new-01")).thenReturn(false);
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> {
            Product p = inv.getArgument(0);
            ReflectionTestUtils.setField(p, "id", 22L);
            return p;
        });

        CatalogDtos.ProductResponse created = catalogService.createProduct(req);

        assertThat(created.id()).isEqualTo(22L);
        assertThat(created.sku()).isEqualTo("HW-NEW-01");
        assertThat(created.featured()).isFalse();
        assertThat(created.lowStock()).isFalse();
        assertThat(created.categorySlug()).isEqualTo("cloud-hardware");
    }

    @Test
    void createProductThrowsOnDuplicateSkuOrMissingCategory() {
        var req = new CatalogDtos.ProductUpsertRequest(
                "HW-NODE-1", "Dup", "Desc", BigDecimal.TEN, 1, null, true, 1L, true
        );
        when(productRepository.existsBySkuIgnoreCase("HW-NODE-1")).thenReturn(true);
        assertThatThrownBy(() -> catalogService.createProduct(req))
                .isInstanceOf(ConflictException.class);

        when(productRepository.existsBySkuIgnoreCase("HW-NODE-1")).thenReturn(false);
        when(categoryRepository.findById(1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> catalogService.createProduct(req))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateProductPreservesFeaturedWhenOmittedAndAllowsExplicitToggle() {
        var omitFeatured = new CatalogDtos.ProductUpsertRequest(
                "hw-node-1", "Updated Node", "Updated desc",
                new BigDecimal("549.00"), 8, "https://img2", false, 1L
        );
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(productRepository.save(any(Product.class))).thenAnswer(inv -> inv.getArgument(0));

        CatalogDtos.ProductResponse updated = catalogService.updateProduct(10L, omitFeatured);
        assertThat(updated.name()).isEqualTo("Updated Node");
        assertThat(updated.active()).isFalse();
        assertThat(updated.featured()).isTrue();

        var clearFeatured = new CatalogDtos.ProductUpsertRequest(
                "hw-node-1", "Updated Node", "Updated desc",
                new BigDecimal("549.00"), 8, "https://img2", true, 1L, false
        );
        assertThat(catalogService.updateProduct(10L, clearFeatured).featured()).isFalse();

        assertThat(catalogService.updateFeatured(10L, true).featured()).isTrue();

        CatalogDtos.ProductResponse restocked = catalogService.updateStock(10L, 42);
        assertThat(restocked.stockQuantity()).isEqualTo(42);
        assertThat(restocked.lowStock()).isFalse();
    }

    @Test
    void updateStockAndFeaturedThrowWhenProductMissing() {
        when(productRepository.findById(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> catalogService.updateStock(404L, 5))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> catalogService.updateFeatured(404L, true))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
