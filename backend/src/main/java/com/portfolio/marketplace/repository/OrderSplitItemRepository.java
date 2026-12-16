package com.portfolio.marketplace.repository;

import com.portfolio.marketplace.domain.OrderSplitItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderSplitItemRepository extends JpaRepository<OrderSplitItemEntity, Long> {
    List<OrderSplitItemEntity> findByOrderIdOrderByIdAsc(Long orderId);
}
