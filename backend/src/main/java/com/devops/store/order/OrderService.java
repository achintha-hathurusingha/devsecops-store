package com.devops.store.order;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.devops.store.admin.AdminAuditService;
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
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.LockTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final Pattern VALID_IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    private final OrderRepository orderRepository;
    private final CartItemRepository cartItemRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final CheckoutIdempotencyRepository idempotencyRepository;
    private final TransactionTemplate defaultTx;
    private final TransactionTemplate requiresNewTx;
    private final CacheManager cacheManager;
    private final MeterRegistry meterRegistry;
    private final AdminAuditService adminAuditService;
    private final int maxRetryAttempts;
    private final long initialBackoffMs;
    private final long maxBackoffMs;
    private final long idempotencyTtlHours;
    private final int inProgressWaitAttempts;
    private final long inProgressWaitMs;

    @Autowired
    public OrderService(
            OrderRepository orderRepository,
            CartItemRepository cartItemRepository,
            ProductRepository productRepository,
            UserRepository userRepository,
            CheckoutIdempotencyRepository idempotencyRepository,
            PlatformTransactionManager transactionManager,
            @Autowired(required = false) CacheManager cacheManager,
            @Autowired(required = false) MeterRegistry meterRegistry,
            @Autowired(required = false) AdminAuditService adminAuditService,
            @Value("${app.checkout.retry.max-attempts:3}") int maxRetryAttempts,
            @Value("${app.checkout.retry.initial-backoff-ms:50}") long initialBackoffMs,
            @Value("${app.checkout.retry.max-backoff-ms:500}") long maxBackoffMs,
            @Value("${app.checkout.idempotency.ttl-hours:24}") long idempotencyTtlHours,
            @Value("${app.checkout.idempotency.in-progress-wait-attempts:5}") int inProgressWaitAttempts,
            @Value("${app.checkout.idempotency.in-progress-wait-ms:40}") long inProgressWaitMs
    ) {
        this.orderRepository = orderRepository;
        this.cartItemRepository = cartItemRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.defaultTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.cacheManager = cacheManager;
        this.meterRegistry = meterRegistry;
        this.adminAuditService = adminAuditService;
        this.maxRetryAttempts = Math.max(1, maxRetryAttempts);
        this.initialBackoffMs = Math.max(0L, initialBackoffMs);
        this.maxBackoffMs = Math.max(this.initialBackoffMs, maxBackoffMs);
        this.idempotencyTtlHours = Math.max(1L, idempotencyTtlHours);
        this.inProgressWaitAttempts = Math.max(1, inProgressWaitAttempts);
        this.inProgressWaitMs = Math.max(0L, inProgressWaitMs);
    }

    public OrderService(
            OrderRepository orderRepository,
            CartItemRepository cartItemRepository,
            ProductRepository productRepository,
            UserRepository userRepository,
            CheckoutIdempotencyRepository idempotencyRepository,
            PlatformTransactionManager transactionManager,
            CacheManager cacheManager,
            MeterRegistry meterRegistry,
            int maxRetryAttempts,
            long initialBackoffMs,
            long maxBackoffMs,
            long idempotencyTtlHours,
            int inProgressWaitAttempts,
            long inProgressWaitMs
    ) {
        this(orderRepository, cartItemRepository, productRepository, userRepository,
                idempotencyRepository, transactionManager, cacheManager, meterRegistry, null,
                maxRetryAttempts, initialBackoffMs, maxBackoffMs, idempotencyTtlHours,
                inProgressWaitAttempts, inProgressWaitMs);
    }

    public OrderDtos.OrderResponse checkout(String userEmail, OrderDtos.CheckoutRequest request) {
        return checkout(userEmail, request, null).order();
    }

    public CheckoutResult checkout(String userEmail, OrderDtos.CheckoutRequest request, String rawIdempotencyKey) {
        String idempotencyKey = normalizeIdempotencyKey(rawIdempotencyKey);
        String normalizedAddress = request.shippingAddress().trim();
        String shippingHash = CartService.sha256Hex(normalizedAddress);
        String suppliedSignature = normalizeBlank(request.cartSignature());
        User user = requireUser(userEmail);

        if (idempotencyKey != null) {
            Optional<CheckoutResult> replay = checkExistingIdempotency(
                    user, idempotencyKey, normalizedAddress, shippingHash, suppliedSignature
            );
            if (replay.isPresent()) {
                return replay.get();
            }

            boolean reserved = reserveIdempotency(
                    user, idempotencyKey, normalizedAddress, shippingHash, suppliedSignature
            );
            if (!reserved) {
                return awaitOrResolveConcurrentDuplicate(
                        user, idempotencyKey, normalizedAddress, shippingHash, suppliedSignature
                );
            }
        }

        try {
            OrderDtos.OrderResponse created = executeCheckoutWithRetry(user, normalizedAddress, idempotencyKey);
            evictProductCachePostCommit();
            incrementCounter("store.checkout.success");
            return new CheckoutResult(created, false);
        } catch (RuntimeException ex) {
            if (idempotencyKey != null) {
                releaseReservation(user.getId(), idempotencyKey);
            }
            incrementCounter("store.checkout.failure");
            throw ex;
        }
    }

    private Optional<CheckoutResult> checkExistingIdempotency(
            User user,
            String idempotencyKey,
            String normalizedAddress,
            String shippingHash,
            String suppliedSignature
    ) {
        Optional<CheckoutIdempotency> existingOpt =
                idempotencyRepository.findByUserIdAndIdempotencyKey(user.getId(), idempotencyKey);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        CheckoutIdempotency existing = existingOpt.get();
        if (existing.isExpired(Instant.now())) {
            requiresNewTx.executeWithoutResult(status -> idempotencyRepository.delete(existing));
            return Optional.empty();
        }
        if (CheckoutIdempotency.STATUS_COMPLETED.equals(existing.getStatus())) {
            return Optional.of(verifyAndBuildReplay(
                    user, existing, normalizedAddress, shippingHash, suppliedSignature
            ));
        }
        return Optional.of(awaitOrResolveConcurrentDuplicate(
                user, idempotencyKey, normalizedAddress, shippingHash, suppliedSignature
        ));
    }

    private boolean reserveIdempotency(
            User user,
            String idempotencyKey,
            String normalizedAddress,
            String shippingHash,
            String suppliedSignature
    ) {
        try {
            requiresNewTx.executeWithoutResult(status -> {
                List<CartItem> liveCart = cartItemRepository.findByUserIdOrderByIdAsc(user.getId());
                if (liveCart.isEmpty()) {
                    throw new BadRequestException("Cannot checkout with an empty cart");
                }
                String liveSignature = CartService.computeCartSignature(liveCart);
                if (suppliedSignature != null && !suppliedSignature.equals(liveSignature)) {
                    throw new ConflictException("Cart changed before checkout; refresh and retry");
                }
                String intentHash = CartService.sha256Hex(normalizedAddress + "|" + liveSignature);

                CheckoutIdempotency reservation = new CheckoutIdempotency();
                reservation.setUserId(user.getId());
                reservation.setIdempotencyKey(idempotencyKey);
                reservation.setShippingHash(shippingHash);
                reservation.setIntentHash(intentHash);
                reservation.setStatus(CheckoutIdempotency.STATUS_IN_PROGRESS);
                reservation.setExpiresAt(Instant.now().plus(Duration.ofHours(idempotencyTtlHours)));
                idempotencyRepository.saveAndFlush(reservation);
            });
            return true;
        } catch (DataIntegrityViolationException ex) {
            return false;
        }
    }

    private CheckoutResult awaitOrResolveConcurrentDuplicate(
            User user,
            String idempotencyKey,
            String normalizedAddress,
            String shippingHash,
            String suppliedSignature
    ) {
        for (int attempt = 0; attempt < inProgressWaitAttempts; attempt++) {
            Optional<CheckoutIdempotency> currentOpt =
                    idempotencyRepository.findByUserIdAndIdempotencyKey(user.getId(), idempotencyKey);
            if (currentOpt.isEmpty()) {
                break;
            }
            CheckoutIdempotency current = currentOpt.get();
            if (CheckoutIdempotency.STATUS_COMPLETED.equals(current.getStatus())) {
                return verifyAndBuildReplay(
                        user, current, normalizedAddress, shippingHash, suppliedSignature
                );
            }
            sleepQuietly(inProgressWaitMs);
        }
        throw new ConflictException("Checkout with this Idempotency-Key is currently in progress; please retry");
    }

    private CheckoutResult verifyAndBuildReplay(
            User user,
            CheckoutIdempotency existing,
            String normalizedAddress,
            String shippingHash,
            String suppliedSignature
    ) {
        boolean matches;
        if (suppliedSignature != null) {
            String candidateIntent = CartService.sha256Hex(normalizedAddress + "|" + suppliedSignature);
            matches = candidateIntent.equals(existing.getIntentHash());
        } else {
            List<CartItem> liveCart = cartItemRepository.findByUserIdOrderByIdAsc(user.getId());
            if (liveCart.isEmpty()) {
                matches = shippingHash.equals(existing.getShippingHash());
            } else {
                String liveIntent = CartService.sha256Hex(
                        normalizedAddress + "|" + CartService.computeCartSignature(liveCart)
                );
                matches = liveIntent.equals(existing.getIntentHash());
            }
        }

        if (!matches) {
            incrementCounter("store.checkout.idempotent_conflict");
            throw new ConflictException("Idempotency-Key already used with a different checkout intent");
        }
        if (existing.getOrderId() == null) {
            throw new ConflictException("Previous checkout for this Idempotency-Key did not complete");
        }
        Order order = orderRepository.findById(existing.getOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found for idempotency key"));
        incrementCounter("store.checkout.idempotent_replay");
        return new CheckoutResult(OrderDtos.OrderResponse.from(order), true);
    }

    private OrderDtos.OrderResponse executeCheckoutWithRetry(
            User user,
            String normalizedAddress,
            String idempotencyKey
    ) {
        for (int attempt = 1; attempt <= maxRetryAttempts; attempt++) {
            try {
                return defaultTx.execute(status ->
                        performCheckoutTransaction(user, normalizedAddress, idempotencyKey)
                );
            } catch (RuntimeException ex) {
                if (!isRetryableConcurrencyFailure(ex)) {
                    throw ex;
                }
                String reason = ex.getClass().getSimpleName();
                if (attempt == maxRetryAttempts) {
                    incrementCounter("store.checkout.db_retry_exhausted", "reason", reason);
                    log.warn("Checkout retry budget exhausted userId={} attempts={} reason={}",
                            user.getId(), attempt, reason);
                    throw new ConflictException("Checkout encountered concurrent contention; please retry");
                }
                incrementCounter("store.checkout.db_retry", "reason", reason);
                long delayMs = computeBackoffWithJitter(attempt);
                log.warn("Retrying checkout after transient DB conflict userId={} attempt={} delayMs={} reason={}",
                        user.getId(), attempt, delayMs, reason);
                sleepQuietly(delayMs);
            }
        }
        throw new ConflictException("Checkout encountered concurrent contention; please retry");
    }

    private OrderDtos.OrderResponse performCheckoutTransaction(
            User user,
            String normalizedAddress,
            String idempotencyKey
    ) {
        // Taking the user row first runs one customer's checkouts one at a time, so the second of two
        // simultaneous requests sees the cart the first one emptied. It must stay the first statement:
        // under REPEATABLE READ the plain cart read below fixes this transaction's snapshot.
        User lockedUser = userRepository.findByIdForUpdate(user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        // Do not load CartItem or Product entities before the product lock. Hibernate would keep the
        // earlier copy and ignore the stock returned by SELECT ... FOR UPDATE.
        List<CartLine> cartLines = cartItemRepository.findLinesByUserId(user.getId());
        if (cartLines.isEmpty()) {
            throw new BadRequestException("Cannot checkout with an empty cart");
        }

        // Consistent ascending product ID order lowers deadlock probability;
        // outer bounded retries handle remaining InnoDB deadlocks / lock timeouts.
        List<Long> sortedProductIds = cartLines.stream()
                .map(CartLine::productId)
                .distinct()
                .sorted()
                .toList();

        List<Product> lockedProducts = productRepository.findAllByIdInForUpdate(sortedProductIds);
        Map<Long, Product> productsById = lockedProducts.stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        Order order = new Order();
        order.setUser(lockedUser);
        order.setOrderNumber("ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        order.setStatus(OrderStatus.PAID);
        order.setShippingAddress(normalizedAddress);
        order.setTrackingNumber("TRK-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase());

        BigDecimal total = BigDecimal.ZERO;
        for (CartLine line : cartLines) {
            Product product = productsById.get(line.productId());
            if (product == null) {
                throw new BadRequestException("Product is no longer available: " + line.productId());
            }
            if (!product.isActive()) {
                throw new BadRequestException("Product is no longer available: " + product.getName());
            }
            if (product.getStockQuantity() < line.quantity()) {
                throw new BadRequestException("Insufficient stock for product: " + product.getName());
            }

            product.setStockQuantity(product.getStockQuantity() - line.quantity());
            productRepository.save(product);

            BigDecimal lineTotal = product.getPrice().multiply(BigDecimal.valueOf(line.quantity()));
            total = total.add(lineTotal);

            OrderItem orderItem = new OrderItem();
            orderItem.setProduct(product);
            orderItem.setProductName(product.getName());
            orderItem.setUnitPrice(product.getPrice());
            orderItem.setQuantity(line.quantity());
            orderItem.setLineTotal(lineTotal);
            order.addItem(orderItem);
        }

        order.setTotalAmount(total);
        Order saved = orderRepository.save(order);
        cartItemRepository.deleteByUserId(user.getId());

        if (idempotencyKey != null) {
            CheckoutIdempotency record = idempotencyRepository
                    .findByUserIdAndIdempotencyKey(user.getId(), idempotencyKey)
                    .orElseThrow(() -> new ConflictException("Checkout idempotency reservation missing"));
            record.setStatus(CheckoutIdempotency.STATUS_COMPLETED);
            record.setOrderId(saved.getId());
            record.setExpiresAt(Instant.now().plus(Duration.ofHours(idempotencyTtlHours)));
            idempotencyRepository.save(record);
        }

        log.info("Order placed orderNumber={} userId={} total={}", saved.getOrderNumber(), user.getId(), total);
        return OrderDtos.OrderResponse.from(saved);
    }

    private void releaseReservation(Long userId, String idempotencyKey) {
        try {
            requiresNewTx.executeWithoutResult(status ->
                    idempotencyRepository.deleteByUserIdAndIdempotencyKeyAndStatus(
                            userId, idempotencyKey, CheckoutIdempotency.STATUS_IN_PROGRESS
                    )
            );
        } catch (RuntimeException cleanupEx) {
            log.warn("Failed to release IN_PROGRESS idempotency reservation userId={} errorType={}",
                    userId, cleanupEx.getClass().getSimpleName());
        }
    }

    private void evictProductCachePostCommit() {
        if (cacheManager == null) {
            return;
        }
        try {
            Cache products = cacheManager.getCache("products");
            if (products != null) {
                products.clear();
            }
        } catch (RuntimeException ex) {
            // ResilientCacheManager already handles errors; extra guard ensures a committed
            // order never reports failure because of a cache outage.
            log.warn("Post-commit product cache clear failed errorType={}", ex.getClass().getSimpleName());
        }
    }

    @Scheduled(cron = "${app.checkout.idempotency.cleanup-cron:0 0 * * * *}")
    @Transactional
    public long purgeExpiredIdempotencyKeys() {
        long removed = idempotencyRepository.deleteByExpiresAtBefore(Instant.now());
        if (removed > 0) {
            log.info("Purged {} expired checkout idempotency record(s)", removed);
        }
        return removed;
    }

    public List<OrderDtos.OrderResponse> listMyOrders(String userEmail) {
        User user = requireUser(userEmail);
        return orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(OrderDtos.OrderResponse::from)
                .toList();
    }

    public OrderDtos.OrderResponse trackOrder(String userEmail, String orderNumber) {
        User user = requireUser(userEmail);
        Order order = orderRepository.findByOrderNumber(orderNumber.trim().toUpperCase())
                .filter(o -> o.getUser().getId().equals(user.getId()) || user.getRole().name().equals("ADMIN"))
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderNumber));
        return OrderDtos.OrderResponse.from(order);
    }

    public List<OrderDtos.OrderResponse> listAllOrders() {
        return orderRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(OrderDtos.OrderResponse::from)
                .toList();
    }

    public OrderDtos.OrderResponse updateStatus(Long orderId, OrderDtos.UpdateStatusRequest request) {
        OrderDtos.OrderResponse updated = defaultTx.execute(status -> applyStatusUpdate(orderId, request));
        if (request.status() == OrderStatus.CANCELLED) {
            evictProductCachePostCommit();
        }
        return updated;
    }

    private OrderDtos.OrderResponse applyStatusUpdate(Long orderId, OrderDtos.UpdateStatusRequest request) {
        // The row lock stops two simultaneous cancellations from both returning the stock.
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderId));
        OrderStatus previous = order.getStatus();
        if (!previous.canTransitionTo(request.status())) {
            throw new ConflictException(
                    "Order status cannot change from " + previous + " to " + request.status());
        }
        if (request.status() == OrderStatus.CANCELLED && previous != OrderStatus.CANCELLED) {
            restockItems(order);
        }
        order.setStatus(request.status());
        if (request.trackingNumber() != null && !request.trackingNumber().isBlank()) {
            order.setTrackingNumber(request.trackingNumber().trim());
        }
        Order updated = orderRepository.save(order);
        if (adminAuditService != null) {
            adminAuditService.record("ORDER_STATUS_UPDATED", "ORDER", updated.getId(),
                    "orderNumber=" + updated.getOrderNumber() + " status=" + previous + "->" + updated.getStatus());
        }
        log.info("Updated order id={} status={}", updated.getId(), updated.getStatus());
        return OrderDtos.OrderResponse.from(updated);
    }

    private void restockItems(Order order) {
        // Ascending product ID order, matching the lock order used by checkout.
        Map<Long, Integer> quantities = new TreeMap<>();
        for (OrderItem item : order.getItems()) {
            quantities.merge(item.getProduct().getId(), item.getQuantity(), Integer::sum);
        }
        quantities.forEach(productRepository::restock);
    }

    static boolean isRetryableConcurrencyFailure(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof DeadlockLoserDataAccessException
                    || cursor instanceof CannotAcquireLockException
                    || cursor instanceof PessimisticLockingFailureException
                    || cursor instanceof LockTimeoutException
                    || cursor instanceof ObjectOptimisticLockingFailureException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private long computeBackoffWithJitter(int attempt) {
        if (initialBackoffMs == 0L) {
            return 0L;
        }
        long exp = Math.min(maxBackoffMs, initialBackoffMs * (1L << Math.min(attempt - 1, 6)));
        long half = Math.max(1L, exp / 2);
        return half + ThreadLocalRandom.current().nextLong(half + 1);
    }

    private String normalizeIdempotencyKey(String rawKey) {
        String trimmed = normalizeBlank(rawKey);
        if (trimmed == null) {
            return null;
        }
        if (!VALID_IDEMPOTENCY_KEY.matcher(trimmed).matches()) {
            throw new BadRequestException("Invalid Idempotency-Key header format");
        }
        return trimmed;
    }

    private void sleepQuietly(long millis) {
        if (millis <= 0L) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private void incrementCounter(String name, String... tags) {
        if (meterRegistry != null) {
            meterRegistry.counter(name, tags).increment();
        }
    }

    private String normalizeBlank(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private User requireUser(String email) {
        return userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
