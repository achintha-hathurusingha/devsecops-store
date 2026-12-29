package com.devops.store.listing;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Every lookup used for managing listings takes the seller's ID, so nobody can reach another seller's listing.
 * Public lookups return only active listings of approved sellers that nobody is buying.
 */
public interface ListingRepository extends JpaRepository<Listing, Long>, JpaSpecificationExecutor<Listing> {

    /** Loads the sellers in the same query instead of one query per listing. */
    @Override
    @EntityGraph(attributePaths = "seller")
    Page<Listing> findAll(Specification<Listing> filters, Pageable pageable);

    @Query("""
            SELECT l FROM Listing l JOIN FETCH l.seller s
            WHERE l.id = :id
              AND l.status = com.devops.store.listing.ListingStatus.ACTIVE
              AND l.saleState = com.devops.store.listing.SaleState.FOR_SALE
              AND s.status = com.devops.store.seller.SellerStatus.APPROVED
            """)
    Optional<Listing> findPublic(@Param("id") Long id);

    @Query("SELECT l FROM Listing l WHERE l.seller.id = :sellerId")
    Page<Listing> findOwned(@Param("sellerId") Long sellerId, Pageable pageable);

    @Query("SELECT l FROM Listing l WHERE l.id = :id AND l.seller.id = :sellerId")
    Optional<Listing> findOwned(@Param("id") Long id, @Param("sellerId") Long sellerId);

    /** Checks without loading the listing. Hibernate would otherwise keep that copy after a later lock. */
    @Query("SELECT COUNT(l) > 0 FROM Listing l WHERE l.id = :id AND l.seller.id = :sellerId")
    boolean isOwned(@Param("id") Long id, @Param("sellerId") Long sellerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM Listing l WHERE l.id = :id AND l.seller.id = :sellerId")
    Optional<Listing> findOwnedForUpdate(@Param("id") Long id, @Param("sellerId") Long sellerId);

    /** For deals, which check for themselves who may act. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM Listing l WHERE l.id = :id")
    Optional<Listing> findByIdForUpdate(@Param("id") Long id);
}
