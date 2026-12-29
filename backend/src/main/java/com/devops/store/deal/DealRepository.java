package com.devops.store.deal;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Lookups for a buyer or seller always include their ID, so nobody can reach another person's deal. Changes
 * lock the row first and load it only then, because Hibernate would keep an older copy.
 */
public interface DealRepository extends JpaRepository<Deal, Long> {

    Optional<Deal> findByBuyerIdAndIdempotencyKey(Long buyerId, String idempotencyKey);

    long countByBuyerIdAndStatus(Long buyerId, DealStatus status);

    @EntityGraph(attributePaths = {"buyer", "seller"})
    Page<Deal> findByBuyerId(Long buyerId, Pageable pageable);

    @EntityGraph(attributePaths = {"buyer", "seller"})
    Page<Deal> findBySellerId(Long sellerId, Pageable pageable);

    @EntityGraph(attributePaths = {"buyer", "seller"})
    Page<Deal> findByStatus(DealStatus status, Pageable pageable);

    @Query("SELECT d FROM Deal d WHERE d.id = :id AND (d.buyer.id = :userId OR d.seller.id = :sellerId)")
    Optional<Deal> findForParty(@Param("id") Long id, @Param("userId") Long userId, @Param("sellerId") Long sellerId);

    Optional<Deal> findByIdAndStatus(Long id, DealStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Deal d WHERE d.id = :id")
    Optional<Deal> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Deal d WHERE d.id = :id AND d.buyer.id = :userId")
    Optional<Deal> findForBuyerForUpdate(@Param("id") Long id, @Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Deal d WHERE d.id = :id AND d.seller.id = :sellerId")
    Optional<Deal> findForSellerForUpdate(@Param("id") Long id, @Param("sellerId") Long sellerId);

    @Query("SELECT d.id FROM Deal d WHERE d.deadlineAt <= :now ORDER BY d.deadlineAt, d.id")
    List<Long> findOverdueIds(@Param("now") Instant now, Pageable limit);
}
