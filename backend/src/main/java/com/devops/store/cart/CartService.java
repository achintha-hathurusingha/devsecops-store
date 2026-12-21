package com.devops.store.cart;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

import com.devops.store.auth.User;
import com.devops.store.auth.UserRepository;
import com.devops.store.catalog.Product;
import com.devops.store.catalog.ProductRepository;
import com.devops.store.common.BadRequestException;
import com.devops.store.common.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CartService {

    private final CartItemRepository cartItemRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;

    public CartService(
            CartItemRepository cartItemRepository,
            UserRepository userRepository,
            ProductRepository productRepository
    ) {
        this.cartItemRepository = cartItemRepository;
        this.userRepository = userRepository;
        this.productRepository = productRepository;
    }

    public CartDtos.CartResponse getCart(String userEmail) {
        User user = requireUser(userEmail);
        return toResponse(cartItemRepository.findByUserIdOrderByIdAsc(user.getId()));
    }

    @Transactional
    public CartDtos.CartResponse addItem(String userEmail, CartDtos.AddCartItemRequest request) {
        User user = requireUser(userEmail);
        Product product = productRepository.findById(request.productId())
                .filter(Product::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Product not available: " + request.productId()));

        CartItem item = cartItemRepository.findByUserIdAndProductId(user.getId(), product.getId())
                .orElseGet(() -> {
                    CartItem created = new CartItem();
                    created.setUser(user);
                    created.setProduct(product);
                    created.setQuantity(0);
                    return created;
                });

        int newQuantity = item.getQuantity() + request.quantity();
        if (newQuantity > product.getStockQuantity()) {
            throw new BadRequestException("Requested quantity exceeds available stock (" + product.getStockQuantity() + ")");
        }
        item.setQuantity(newQuantity);
        cartItemRepository.save(item);

        return toResponse(cartItemRepository.findByUserIdOrderByIdAsc(user.getId()));
    }

    @Transactional
    public CartDtos.CartResponse updateQuantity(String userEmail, Long itemId, int quantity) {
        User user = requireUser(userEmail);
        CartItem item = cartItemRepository.findById(itemId)
                .filter(ci -> ci.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Cart item not found: " + itemId));

        if (quantity > item.getProduct().getStockQuantity()) {
            throw new BadRequestException("Requested quantity exceeds available stock (" + item.getProduct().getStockQuantity() + ")");
        }
        item.setQuantity(quantity);
        cartItemRepository.save(item);
        return toResponse(cartItemRepository.findByUserIdOrderByIdAsc(user.getId()));
    }

    @Transactional
    public CartDtos.CartResponse removeItem(String userEmail, Long itemId) {
        User user = requireUser(userEmail);
        CartItem item = cartItemRepository.findById(itemId)
                .filter(ci -> ci.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Cart item not found: " + itemId));
        cartItemRepository.delete(item);
        return toResponse(cartItemRepository.findByUserIdOrderByIdAsc(user.getId()));
    }

    @Transactional
    public void clearCart(String userEmail) {
        User user = requireUser(userEmail);
        cartItemRepository.deleteByUserId(user.getId());
    }

    /**
     * Computes a deterministic SHA-256 signature of the sorted (productId:quantity) pairs
     * so checkout idempotency detects changes in cart contents as well as shipping address.
     */
    public static String computeCartSignature(List<CartItem> items) {
        if (items == null || items.isEmpty()) {
            return "";
        }
        String canonical = items.stream()
                .sorted(Comparator.comparing(item -> item.getProduct().getId()))
                .map(item -> item.getProduct().getId() + ":" + item.getQuantity())
                .collect(Collectors.joining(","));
        return sha256Hex(canonical);
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private User requireUser(String email) {
        return userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private CartDtos.CartResponse toResponse(List<CartItem> items) {
        List<CartDtos.CartItemResponse> dtos = items.stream()
                .map(CartDtos.CartItemResponse::from)
                .toList();
        int totalItems = dtos.stream().mapToInt(CartDtos.CartItemResponse::quantity).sum();
        BigDecimal subtotal = dtos.stream()
                .map(CartDtos.CartItemResponse::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartDtos.CartResponse(dtos, totalItems, subtotal, computeCartSignature(items));
    }
}
