package com.portfolio.marketplace.repository;

import com.portfolio.marketplace.domain.SettlementBatchEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SettlementBatchRepository extends JpaRepository<SettlementBatchEntity, Long> {
    Optional<SettlementBatchEntity> findByIdempotencyKey(String idempotencyKey);
    Optional<SettlementBatchEntity> findByBatchCode(String batchCode);
    Page<SettlementBatchEntity> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);
}
