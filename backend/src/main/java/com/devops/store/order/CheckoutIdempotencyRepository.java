package com.devops.store.order;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CheckoutIdempotencyRepository extends JpaRepository<CheckoutIdempotency, Long> {

    Optional<CheckoutIdempotency> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    long deleteByExpiresAtBefore(Instant cutoff);

    long deleteByUserIdAndIdempotencyKeyAndStatus(Long userId, String idempotencyKey, String status);
}
