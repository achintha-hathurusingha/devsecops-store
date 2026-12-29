package com.devops.store.deal;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DealPaymentRepository extends JpaRepository<DealPayment, Long> {

    boolean existsByGatewayReference(String gatewayReference);

    List<DealPayment> findByDealIdAndStatus(Long dealId, DealPayment.Status status);

    /** Only the deal's ID, so that the payment itself is read after the deal has been locked. */
    @Query("SELECT p.dealId FROM DealPayment p WHERE p.id = :id")
    Optional<Long> findDealId(@Param("id") Long id);

    List<DealPayment> findByStatusOrderById(DealPayment.Status status, Pageable limit);
}
