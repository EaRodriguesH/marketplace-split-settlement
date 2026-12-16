package com.portfolio.marketplace.repository;

import com.portfolio.marketplace.domain.OrderRefundEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrderRefundRepository extends JpaRepository<OrderRefundEntity, Long> {
    Optional<OrderRefundEntity> findByIdempotencyKey(String idempotencyKey);
    List<OrderRefundEntity> findByOrderIdOrderByIdAsc(Long orderId);
}
