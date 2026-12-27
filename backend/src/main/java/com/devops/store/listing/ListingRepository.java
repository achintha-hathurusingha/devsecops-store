package com.devops.store.listing;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Every lookup used for managing listings takes the seller's ID, so nobody can reach another seller's listing. */
public interface ListingRepository extends JpaRepository<Listing, Long> {

    @Query("SELECT l FROM Listing l WHERE l.seller.id = :sellerId")
    Page<Listing> findOwned(@Param("sellerId") Long sellerId, Pageable pageable);

    @Query("SELECT l FROM Listing l WHERE l.id = :id AND l.seller.id = :sellerId")
    Optional<Listing> findOwned(@Param("id") Long id, @Param("sellerId") Long sellerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM Listing l WHERE l.id = :id AND l.seller.id = :sellerId")
    Optional<Listing> findOwnedForUpdate(@Param("id") Long id, @Param("sellerId") Long sellerId);
}
