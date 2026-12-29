package com.devops.store.deal;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DealEventRepository extends JpaRepository<DealEvent, Long> {

    List<DealEvent> findByDealIdOrderById(Long dealId);
}
