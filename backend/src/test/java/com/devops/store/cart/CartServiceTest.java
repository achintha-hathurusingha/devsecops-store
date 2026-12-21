package com.devops.store.cart;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import com.devops.store.auth.Role;
import com.devops.store.auth.User;
import com.devops.store.auth.UserRepository;
import com.devops.store.catalog.Product;
import com.devops.store.catalog.ProductRepository;
import com.devops.store.common.BadRequestException;
import com.devops.store.common.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {

    @Mock
    private CartItemRepository cartItemRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ProductRepository productRepository;

    private CartService cartService;
    private User user;
    private Product product;
    private CartItem cartItem;

    @BeforeEach
    void setUp() {
        cartService = new CartService(cartItemRepository, userRepository, productRepository);

        user = new User();
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setEmail("customer@devopsstore.local");
        user.setRole(Role.CUSTOMER);

        product = new Product();
        ReflectionTestUtils.setField(product, "id", 10L);
        product.setSku("SEC-KEY");
        product.setName("FIDO2 Key");
        product.setPrice(new BigDecimal("55.00"));
        product.setStockQuantity(5);
        product.setActive(true);

        cartItem = new CartItem();
        ReflectionTestUtils.setField(cartItem, "id", 100L);
        cartItem.setUser(user);
        cartItem.setProduct(product);
        cartItem.setQuantity(2);
    }

    @Test
    void getCartComputesTotals() {
        when(userRepository.findByEmailIgnoreCase(user.getEmail())).thenReturn(Optional.of(user));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));

        CartDtos.CartResponse response = cartService.getCart(user.getEmail());

        assertThat(response.totalItems()).isEqualTo(2);
        assertThat(response.subtotal()).isEqualByComparingTo("110.00");
        assertThat(response.items()).hasSize(1);
        assertThat(response.cartSignature()).hasSize(64);
    }

    @Test
    void computeCartSignatureIsDeterministicAcrossOrderingAndEmptyForEmptyCart() {
        Product second = new Product();
        ReflectionTestUtils.setField(second, "id", 20L);
        second.setPrice(new BigDecimal("10.00"));
        CartItem secondItem = new CartItem();
        secondItem.setUser(user);
        secondItem.setProduct(second);
        secondItem.setQuantity(1);

        String sigA = CartService.computeCartSignature(List.of(cartItem, secondItem));
        String sigB = CartService.computeCartSignature(List.of(secondItem, cartItem));

        assertThat(sigA).isEqualTo(sigB).hasSize(64);
        assertThat(CartService.computeCartSignature(List.of())).isEmpty();
        assertThat(CartService.computeCartSignature(null)).isEmpty();
    }

    @Test
    void addItemCreatesNewEntryAndRejectsExcessStock() {
        when(userRepository.findByEmailIgnoreCase(user.getEmail())).thenReturn(Optional.of(user));
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(cartItemRepository.findByUserIdAndProductId(1L, 10L)).thenReturn(Optional.empty());
        when(cartItemRepository.save(any(CartItem.class))).thenAnswer(inv -> inv.getArgument(0));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));

        CartDtos.CartResponse response = cartService.addItem(
                user.getEmail(), new CartDtos.AddCartItemRequest(10L, 2)
        );
        assertThat(response.totalItems()).isEqualTo(2);

        assertThatThrownBy(() -> cartService.addItem(user.getEmail(), new CartDtos.AddCartItemRequest(10L, 6)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("exceeds available stock");
    }

    @Test
    void addItemRejectsInactiveProduct() {
        product.setActive(false);
        when(userRepository.findByEmailIgnoreCase(user.getEmail())).thenReturn(Optional.of(user));
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> cartService.addItem(user.getEmail(), new CartDtos.AddCartItemRequest(10L, 1)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateQuantityValidatesOwnershipAndStock() {
        when(userRepository.findByEmailIgnoreCase(user.getEmail())).thenReturn(Optional.of(user));
        when(cartItemRepository.findById(100L)).thenReturn(Optional.of(cartItem));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));

        CartDtos.CartResponse updated = cartService.updateQuantity(user.getEmail(), 100L, 4);
        assertThat(cartItem.getQuantity()).isEqualTo(4);
        assertThat(updated.subtotal()).isEqualByComparingTo("220.00");

        assertThatThrownBy(() -> cartService.updateQuantity(user.getEmail(), 100L, 9))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void removeItemAndClearCartDeleteRecords() {
        when(userRepository.findByEmailIgnoreCase(user.getEmail())).thenReturn(Optional.of(user));
        when(cartItemRepository.findById(100L)).thenReturn(Optional.of(cartItem));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of());

        CartDtos.CartResponse afterRemove = cartService.removeItem(user.getEmail(), 100L);
        verify(cartItemRepository).delete(cartItem);
        assertThat(afterRemove.items()).isEmpty();

        cartService.clearCart(user.getEmail());
        verify(cartItemRepository).deleteByUserId(1L);
    }
}
