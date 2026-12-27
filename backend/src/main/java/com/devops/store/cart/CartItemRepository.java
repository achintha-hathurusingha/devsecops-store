package com.devops.store.cart;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {
    List<CartItem> findByUserIdOrderByIdAsc(Long userId);
    Optional<CartItem> findByUserIdAndProductId(Long userId, Long productId);
    void deleteByUserId(Long userId);

    /**
     * Reads cart contents without loading {@code CartItem.product} (which is eager), so checkout can
     * take its stock from the locked product rows instead of a copy loaded before the lock.
     */
    @Query("""
            SELECT new com.devops.store.cart.CartLine(ci.product.id, ci.quantity)
            FROM CartItem ci
            WHERE ci.user.id = :userId
            ORDER BY ci.product.id ASC
            """)
    List<CartLine> findLinesByUserId(@Param("userId") Long userId);
}
