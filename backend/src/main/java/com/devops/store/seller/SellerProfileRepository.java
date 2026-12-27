package com.devops.store.seller;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SellerProfileRepository extends JpaRepository<SellerProfile, Long> {

    @Query("SELECT s FROM SellerProfile s WHERE LOWER(s.user.email) = LOWER(:email)")
    Optional<SellerProfile> findByUserEmail(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SellerProfile s WHERE s.user.id = :userId")
    Optional<SellerProfile> findByUserIdForUpdate(@Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SellerProfile s WHERE s.id = :id")
    Optional<SellerProfile> findByIdForUpdate(@Param("id") Long id);

    @Query(
            value = "SELECT s FROM SellerProfile s JOIN FETCH s.user WHERE (:status IS NULL OR s.status = :status)",
            countQuery = "SELECT COUNT(s) FROM SellerProfile s WHERE (:status IS NULL OR s.status = :status)"
    )
    Page<SellerProfile> findForReview(@Param("status") SellerStatus status, Pageable pageable);
}
