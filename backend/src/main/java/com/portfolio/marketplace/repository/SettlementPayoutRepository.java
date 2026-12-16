package com.portfolio.marketplace.repository;

import com.portfolio.marketplace.domain.SettlementPayoutEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SettlementPayoutRepository extends JpaRepository<SettlementPayoutEntity, Long> {
    List<SettlementPayoutEntity> findByBatchIdOrderByIdAsc(Long batchId);
}
