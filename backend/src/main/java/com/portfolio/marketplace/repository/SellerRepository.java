package com.portfolio.marketplace.repository;

import com.portfolio.marketplace.domain.SellerEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SellerRepository extends JpaRepository<SellerEntity, Long> {

    Optional<SellerEntity> findBySellerCodeIgnoreCase(String sellerCode);

    @Query("SELECT s.id FROM SellerEntity s WHERE UPPER(s.sellerCode) = UPPER(:code)")
    Optional<Long> findIdBySellerCodeIgnoreCase(@Param("code") String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SellerEntity s WHERE s.id IN :ids ORDER BY s.id ASC")
    List<SellerEntity> findAllByIdInForUpdateOrdered(@Param("ids") Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SellerEntity s WHERE s.availableBalanceCents > 0 AND s.active = true ORDER BY s.id ASC")
    List<SellerEntity> findEligibleForSettlementForUpdate();
}
