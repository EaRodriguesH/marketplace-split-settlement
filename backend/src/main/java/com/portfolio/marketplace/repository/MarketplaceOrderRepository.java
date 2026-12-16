package com.portfolio.marketplace.repository;

import com.portfolio.marketplace.domain.MarketplaceOrderEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MarketplaceOrderRepository extends JpaRepository<MarketplaceOrderEntity, Long> {

    Optional<MarketplaceOrderEntity> findByOrderCode(String orderCode);
    Optional<MarketplaceOrderEntity> findByIdempotencyKey(String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM MarketplaceOrderEntity o WHERE o.orderCode = :orderCode")
    Optional<MarketplaceOrderEntity> findByOrderCodeForUpdate(@Param("orderCode") String orderCode);

    @Query("""
            SELECT o FROM MarketplaceOrderEntity o
            WHERE (:status IS NULL OR o.status = CAST(:status AS string))
            ORDER BY o.createdAt DESC, o.id DESC
            """)
    Page<MarketplaceOrderEntity> search(@Param("status") String status, Pageable pageable);
}
