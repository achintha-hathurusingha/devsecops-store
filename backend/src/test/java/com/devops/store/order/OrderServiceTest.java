package com.devops.store.order;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.devops.store.auth.Role;
import com.devops.store.auth.User;
import com.devops.store.auth.UserRepository;
import com.devops.store.cart.CartItem;
import com.devops.store.cart.CartItemRepository;
import com.devops.store.cart.CartLine;
import com.devops.store.cart.CartService;
import com.devops.store.catalog.Product;
import com.devops.store.catalog.ProductRepository;
import com.devops.store.common.BadRequestException;
import com.devops.store.common.ConflictException;
import com.devops.store.common.ResourceNotFoundException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private CartItemRepository cartItemRepository;
    @Mock
    private ProductRepository productRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private CheckoutIdempotencyRepository idempotencyRepository;
    @Mock
    private CacheManager cacheManager;

    private SimpleMeterRegistry meterRegistry;
    private OrderService orderService;
    private User customer;
    private User admin;
    private Product product;
    private Product secondProduct;
    private CartItem cartItem;
    private CartItem secondCartItem;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        PlatformTransactionManager txManager = new NoOpTransactionManager();

        orderService = new OrderService(
                orderRepository,
                cartItemRepository,
                productRepository,
                userRepository,
                idempotencyRepository,
                txManager,
                cacheManager,
                meterRegistry,
                3,
                0L,
                0L,
                24L,
                3,
                0L
        );

        customer = new User();
        ReflectionTestUtils.setField(customer, "id", 1L);
        customer.setEmail("customer@devopsstore.local");
        customer.setRole(Role.CUSTOMER);

        admin = new User();
        ReflectionTestUtils.setField(admin, "id", 2L);
        admin.setEmail("admin@devopsstore.local");
        admin.setRole(Role.ADMIN);

        product = new Product();
        ReflectionTestUtils.setField(product, "id", 10L);
        product.setName("GitOps Hoodie");
        product.setPrice(new BigDecimal("68.00"));
        product.setStockQuantity(10);
        product.setActive(true);

        secondProduct = new Product();
        ReflectionTestUtils.setField(secondProduct, "id", 20L);
        secondProduct.setName("K8s Node");
        secondProduct.setPrice(new BigDecimal("100.00"));
        secondProduct.setStockQuantity(5);
        secondProduct.setActive(true);

        cartItem = new CartItem();
        cartItem.setUser(customer);
        cartItem.setProduct(product);
        cartItem.setQuantity(2);

        secondCartItem = new CartItem();
        secondCartItem.setUser(customer);
        secondCartItem.setProduct(secondProduct);
        secondCartItem.setQuantity(1);

        lenient().when(userRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(customer));
        // Checkout reads product ids and quantities only; derive them from whatever cart a test stubs.
        lenient().when(cartItemRepository.findLinesByUserId(1L)).thenAnswer(inv ->
                cartItemRepository.findByUserIdOrderByIdAsc(1L).stream()
                        .map(item -> new CartLine(item.getProduct().getId(), item.getQuantity()))
                        .sorted(Comparator.comparing(CartLine::productId))
                        .toList());
    }

    @Test
    void checkoutLocksProductsInAscendingOrderDeductsStockAndClearsCart() {
        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(secondCartItem, cartItem));
        when(productRepository.findAllByIdInForUpdate(List.of(10L, 20L)))
                .thenReturn(List.of(product, secondProduct));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            ReflectionTestUtils.setField(o, "id", 50L);
            return o;
        });

        OrderDtos.OrderResponse res = orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest("123 Cloud Lane, Colombo")
        );

        assertThat(res.id()).isEqualTo(50L);
        assertThat(res.status()).isEqualTo(OrderStatus.PAID);
        assertThat(res.totalAmount()).isEqualByComparingTo("236.00");
        assertThat(res.orderNumber()).startsWith("ORD-");
        assertThat(res.trackingNumber()).startsWith("TRK-");
        assertThat(product.getStockQuantity()).isEqualTo(8);
        assertThat(secondProduct.getStockQuantity()).isEqualTo(4);
        verify(productRepository).findAllByIdInForUpdate(List.of(10L, 20L));
        verify(cartItemRepository).deleteByUserId(1L);
        assertThat(meterRegistry.counter("store.checkout.success").count()).isEqualTo(1.0);
    }

    @Test
    void checkoutRetriesTransientDeadlockAndRecordsSuccessMetric() {
        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));
        AtomicInteger calls = new AtomicInteger();
        when(productRepository.findAllByIdInForUpdate(List.of(10L))).thenAnswer(inv -> {
            if (calls.incrementAndGet() == 1) {
                throw new DeadlockLoserDataAccessException("Simulated deadlock", new RuntimeException());
            }
            return List.of(product);
        });
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            ReflectionTestUtils.setField(o, "id", 51L);
            return o;
        });

        CheckoutResult result = orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest("123 Cloud Lane"), null
        );

        assertThat(result.replayed()).isFalse();
        assertThat(result.order().id()).isEqualTo(51L);
        assertThat(calls.get()).isEqualTo(2);
        assertThat(meterRegistry.counter(
                "store.checkout.db_retry", "reason", "DeadlockLoserDataAccessException").count())
                .isEqualTo(1.0);
    }

    @Test
    void checkoutExhaustedRetriesThrowsConflictAndReleasesReservation() {
        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(idempotencyRepository.findByUserIdAndIdempotencyKey(1L, "idem-retry")).thenReturn(Optional.empty());
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));
        when(productRepository.findAllByIdInForUpdate(List.of(10L)))
                .thenThrow(new CannotAcquireLockException("lock wait timeout"));

        assertThatThrownBy(() -> orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest("123 Cloud Lane"), "idem-retry"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("concurrent contention");

        verify(idempotencyRepository).deleteByUserIdAndIdempotencyKeyAndStatus(
                1L, "idem-retry", CheckoutIdempotency.STATUS_IN_PROGRESS
        );
        assertThat(meterRegistry.counter(
                "store.checkout.db_retry_exhausted", "reason", "CannotAcquireLockException").count())
                .isEqualTo(1.0);
        assertThat(meterRegistry.counter("store.checkout.failure").count()).isEqualTo(1.0);
    }

    @Test
    void checkoutWithIdempotencyKeyCommitsAtomicallyAndReplaysAfterCartCleared() {
        String address = "42 Cloud Way, Moratuwa";
        String sig = CartService.computeCartSignature(List.of(cartItem));
        AtomicReference<CheckoutIdempotency> stored = new AtomicReference<>();

        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(idempotencyRepository.findByUserIdAndIdempotencyKey(1L, "key-abc"))
                .thenAnswer(inv -> Optional.ofNullable(stored.get()));
        when(idempotencyRepository.saveAndFlush(any(CheckoutIdempotency.class))).thenAnswer(inv -> {
            CheckoutIdempotency r = inv.getArgument(0);
            stored.set(r);
            return r;
        });
        when(idempotencyRepository.save(any(CheckoutIdempotency.class))).thenAnswer(inv -> {
            CheckoutIdempotency r = inv.getArgument(0);
            stored.set(r);
            return r;
        });
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));
        when(productRepository.findAllByIdInForUpdate(List.of(10L))).thenReturn(List.of(product));

        Order persistedOrder = new Order();
        ReflectionTestUtils.setField(persistedOrder, "id", 77L);
        persistedOrder.setUser(customer);
        persistedOrder.setOrderNumber("ORD-IDEM7777");
        persistedOrder.setStatus(OrderStatus.PAID);
        persistedOrder.setTotalAmount(new BigDecimal("136.00"));
        persistedOrder.setShippingAddress(address);

        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            ReflectionTestUtils.setField(o, "id", 77L);
            o.setOrderNumber("ORD-IDEM7777");
            return o;
        });
        when(orderRepository.findById(77L)).thenReturn(Optional.of(persistedOrder));

        // 1. Fresh checkout succeeds and marks reservation COMPLETED
        CheckoutResult first = orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest(address, sig), "key-abc"
        );
        assertThat(first.replayed()).isFalse();
        assertThat(first.order().orderNumber()).isEqualTo("ORD-IDEM7777");
        assertThat(stored.get().getStatus()).isEqualTo(CheckoutIdempotency.STATUS_COMPLETED);
        assertThat(product.getStockQuantity()).isEqualTo(8);

        // 2. Cart is now empty; retry WITH cartSignature replays order
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of());
        CheckoutResult replayWithSig = orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest(address, sig), "key-abc"
        );
        assertThat(replayWithSig.replayed()).isTrue();
        assertThat(replayWithSig.order().orderNumber()).isEqualTo("ORD-IDEM7777");

        // 3. Retry WITHOUT cartSignature when cart is empty and shipping matches replays order
        CheckoutResult replayLegacy = orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest(address), "key-abc"
        );
        assertThat(replayLegacy.replayed()).isTrue();
        assertThat(product.getStockQuantity()).isEqualTo(8);
        assertThat(meterRegistry.counter("store.checkout.idempotent_replay").count()).isEqualTo(2.0);

        // 4. Reusing same key with a different cart (Keyboard x 2) returns 409 Conflict
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(secondCartItem));
        assertThatThrownBy(() -> orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest(address), "key-abc"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("different checkout intent");

        // 5. Reusing same key with different shipping address returns 409 Conflict
        assertThatThrownBy(() -> orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest("999 Other Street", sig), "key-abc"))
                .isInstanceOf(ConflictException.class);
        assertThat(meterRegistry.counter("store.checkout.idempotent_conflict").count()).isEqualTo(2.0);
    }

    @Test
    void checkoutRejectsMalformedIdempotencyKeyAndStaleCartSignature() {
        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));

        assertThatThrownBy(() -> orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest("123 Cloud Lane"), "bad key with spaces"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Invalid Idempotency-Key");

        when(idempotencyRepository.findByUserIdAndIdempotencyKey(1L, "stale-sig-key")).thenReturn(Optional.empty());
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));

        assertThatThrownBy(() -> orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest("123 Cloud Lane", "deadbeef"), "stale-sig-key"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Cart changed before checkout");
    }

    @Test
    void simultaneousDuplicateReservationWaitsForCompletedOrderOrConflictsIfStillInProgress() {
        String address = "42 Cloud Way";
        String sig = CartService.computeCartSignature(List.of(cartItem));
        String intentHash = CartService.sha256Hex(address + "|" + sig);

        CheckoutIdempotency inProgress = new CheckoutIdempotency();
        inProgress.setUserId(1L);
        inProgress.setIdempotencyKey("race-key");
        inProgress.setShippingHash(CartService.sha256Hex(address));
        inProgress.setIntentHash(intentHash);
        inProgress.setStatus(CheckoutIdempotency.STATUS_IN_PROGRESS);
        inProgress.setExpiresAt(Instant.now().plus(Duration.ofHours(1)));

        CheckoutIdempotency completed = new CheckoutIdempotency();
        completed.setUserId(1L);
        completed.setIdempotencyKey("race-key");
        completed.setShippingHash(CartService.sha256Hex(address));
        completed.setIntentHash(intentHash);
        completed.setStatus(CheckoutIdempotency.STATUS_COMPLETED);
        completed.setOrderId(90L);
        completed.setExpiresAt(Instant.now().plus(Duration.ofHours(1)));

        Order order = new Order();
        ReflectionTestUtils.setField(order, "id", 90L);
        order.setUser(customer);
        order.setOrderNumber("ORD-RACE0090");
        order.setStatus(OrderStatus.PAID);
        order.setTotalAmount(new BigDecimal("136.00"));
        order.setShippingAddress(address);

        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));
        when(idempotencyRepository.saveAndFlush(any(CheckoutIdempotency.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));
        when(idempotencyRepository.findByUserIdAndIdempotencyKey(1L, "race-key"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(inProgress))
                .thenReturn(Optional.of(completed));
        when(orderRepository.findById(90L)).thenReturn(Optional.of(order));

        CheckoutResult result = orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest(address, sig), "race-key"
        );
        assertThat(result.replayed()).isTrue();
        assertThat(result.order().orderNumber()).isEqualTo("ORD-RACE0090");

        // Still IN_PROGRESS after bounded waits -> 409 Conflict
        when(idempotencyRepository.findByUserIdAndIdempotencyKey(1L, "stuck-key"))
                .thenReturn(Optional.of(inProgress));
        assertThatThrownBy(() -> orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest(address, sig), "stuck-key"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("currently in progress");
    }

    @Test
    void postCommitCacheFailureDoesNotFailCommittedCheckout() {
        Cache failingCache = mock(Cache.class);
        doThrow(new RuntimeException("Redis down")).when(failingCache).clear();
        when(cacheManager.getCache("products")).thenReturn(failingCache);
        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));
        when(productRepository.findAllByIdInForUpdate(List.of(10L))).thenReturn(List.of(product));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            ReflectionTestUtils.setField(o, "id", 55L);
            return o;
        });

        OrderDtos.OrderResponse res = orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest("123 Cloud Lane")
        );
        assertThat(res.id()).isEqualTo(55L);
        verify(failingCache).clear();
    }

    @Test
    void checkoutRejectsEmptyCartInactiveProductOrLowStock() {
        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of());

        assertThatThrownBy(() -> orderService.checkout(customer.getEmail(), new OrderDtos.CheckoutRequest("Addr 1")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("empty cart");

        product.setActive(false);
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));
        when(productRepository.findAllByIdInForUpdate(anyList())).thenReturn(List.of(product));
        assertThatThrownBy(() -> orderService.checkout(customer.getEmail(), new OrderDtos.CheckoutRequest("Addr 1")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("no longer available");

        product.setActive(true);
        product.setStockQuantity(1);
        assertThatThrownBy(() -> orderService.checkout(customer.getEmail(), new OrderDtos.CheckoutRequest("Addr 1")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Insufficient stock");
        verify(orderRepository, never()).save(any());
    }

    @Test
    void purgeExpiredIdempotencyKeysDeletesExpiredRecords() {
        when(idempotencyRepository.deleteByExpiresAtBefore(any(Instant.class))).thenReturn(4L);
        assertThat(orderService.purgeExpiredIdempotencyKeys()).isEqualTo(4L);
    }

    @Test
    void expiredExistingKeyIsDeletedAndProceedsAsFreshCheckout() {
        CheckoutIdempotency expired = new CheckoutIdempotency();
        expired.setUserId(1L);
        expired.setIdempotencyKey("old-key");
        expired.setStatus(CheckoutIdempotency.STATUS_COMPLETED);
        expired.setExpiresAt(Instant.now().minus(Duration.ofHours(1)));

        CheckoutIdempotency active = new CheckoutIdempotency();
        active.setUserId(1L);
        active.setIdempotencyKey("old-key");
        active.setStatus(CheckoutIdempotency.STATUS_IN_PROGRESS);
        active.setExpiresAt(Instant.now().plus(Duration.ofHours(24)));

        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(idempotencyRepository.findByUserIdAndIdempotencyKey(1L, "old-key"))
                .thenReturn(Optional.of(expired))
                .thenReturn(Optional.of(active));
        when(cartItemRepository.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(cartItem));
        when(productRepository.findAllByIdInForUpdate(List.of(10L))).thenReturn(List.of(product));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            ReflectionTestUtils.setField(o, "id", 88L);
            return o;
        });

        CheckoutResult result = orderService.checkout(
                customer.getEmail(), new OrderDtos.CheckoutRequest("123 Cloud Lane"), "old-key"
        );
        verify(idempotencyRepository).delete(expired);
        assertThat(result.replayed()).isFalse();
        assertThat(result.order().id()).isEqualTo(88L);
    }

    @Test
    void trackOrderAllowsOwnerAndAdminButBlocksOtherUsers() {
        Order order = new Order();
        ReflectionTestUtils.setField(order, "id", 50L);
        order.setUser(customer);
        order.setOrderNumber("ORD-12345678");
        order.setStatus(OrderStatus.PAID);
        order.setTotalAmount(new BigDecimal("68.00"));
        order.setShippingAddress("123 Cloud Lane");

        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(userRepository.findByEmailIgnoreCase(admin.getEmail())).thenReturn(Optional.of(admin));
        when(orderRepository.findByOrderNumber("ORD-12345678")).thenReturn(Optional.of(order));

        assertThat(orderService.trackOrder(customer.getEmail(), "ord-12345678").orderNumber())
                .isEqualTo("ORD-12345678");
        assertThat(orderService.trackOrder(admin.getEmail(), "ORD-12345678").id()).isEqualTo(50L);

        User stranger = new User();
        ReflectionTestUtils.setField(stranger, "id", 99L);
        stranger.setEmail("other@devopsstore.local");
        stranger.setRole(Role.CUSTOMER);
        when(userRepository.findByEmailIgnoreCase(stranger.getEmail())).thenReturn(Optional.of(stranger));

        assertThatThrownBy(() -> orderService.trackOrder(stranger.getEmail(), "ORD-12345678"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void listAndUpdateOrderStatus() {
        Order order = new Order();
        ReflectionTestUtils.setField(order, "id", 50L);
        order.setUser(customer);
        order.setOrderNumber("ORD-12345678");
        order.setStatus(OrderStatus.PAID);
        order.setTotalAmount(new BigDecimal("68.00"));
        order.setShippingAddress("123 Cloud Lane");

        when(userRepository.findByEmailIgnoreCase(customer.getEmail())).thenReturn(Optional.of(customer));
        when(orderRepository.findByUserIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(order));
        when(orderRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(orderService.listMyOrders(customer.getEmail())).hasSize(1);
        assertThat(orderService.listAllOrders()).hasSize(1);

        OrderDtos.OrderResponse updated = orderService.updateStatus(
                50L, new OrderDtos.UpdateStatusRequest(OrderStatus.SHIPPED, "TRK-CUSTOM99")
        );
        assertThat(updated.status()).isEqualTo(OrderStatus.SHIPPED);
        assertThat(updated.trackingNumber()).isEqualTo("TRK-CUSTOM99");
        verify(productRepository, never()).restock(any(), anyInt());
    }

    @Test
    void cancellingReturnsStockOnceAndCancelledOrdersCannotBeReopened() {
        Cache productsCache = mock(Cache.class);
        when(cacheManager.getCache("products")).thenReturn(productsCache);
        Order order = new Order();
        ReflectionTestUtils.setField(order, "id", 50L);
        order.setUser(customer);
        order.setOrderNumber("ORD-12345678");
        order.setStatus(OrderStatus.PAID);
        order.setTotalAmount(new BigDecimal("236.00"));
        order.setShippingAddress("123 Cloud Lane");
        order.addItem(orderItem(secondProduct, 1));
        order.addItem(orderItem(product, 2));
        when(orderRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        var cancel = new OrderDtos.UpdateStatusRequest(OrderStatus.CANCELLED, null);

        assertThat(orderService.updateStatus(50L, cancel).status()).isEqualTo(OrderStatus.CANCELLED);
        InOrder ascendingIds = inOrder(productRepository, productsCache);
        ascendingIds.verify(productRepository).restock(10L, 2);
        ascendingIds.verify(productRepository).restock(20L, 1);
        ascendingIds.verify(productsCache).clear();

        orderService.updateStatus(50L, cancel);
        verify(productRepository, times(2)).restock(any(), anyInt());

        assertThatThrownBy(() -> orderService.updateStatus(
                50L, new OrderDtos.UpdateStatusRequest(OrderStatus.PAID, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Order status cannot change from CANCELLED to PAID");
    }

    private static OrderItem orderItem(Product product, int quantity) {
        OrderItem item = new OrderItem();
        item.setProduct(product);
        item.setProductName(product.getName());
        item.setUnitPrice(product.getPrice());
        item.setQuantity(quantity);
        item.setLineTotal(product.getPrice().multiply(BigDecimal.valueOf(quantity)));
        return item;
    }

    private static final class NoOpTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {}

        @Override
        protected void doCommit(DefaultTransactionStatus status) {}

        @Override
        protected void doRollback(DefaultTransactionStatus status) {}
    }
}
