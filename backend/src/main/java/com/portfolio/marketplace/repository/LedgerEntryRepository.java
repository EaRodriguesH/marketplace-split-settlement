package com.portfolio.marketplace.repository;

import com.portfolio.marketplace.domain.LedgerEntryEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntryEntity, Long> {

    List<LedgerEntryEntity> findByTransactionRefOrderByIdAsc(String transactionRef);

    @Query("""
            SELECT l FROM LedgerEntryEntity l
            WHERE (:accountCode IS NULL OR l.accountCode = CAST(:accountCode AS string))
              AND (:transactionRef IS NULL OR l.transactionRef = CAST(:transactionRef AS string))
            ORDER BY l.createdAt DESC, l.id DESC
            """)
    Page<LedgerEntryEntity> search(@Param("accountCode") String accountCode,
                                   @Param("transactionRef") String transactionRef,
                                   Pageable pageable);
}
