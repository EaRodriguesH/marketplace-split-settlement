package com.portfolio.marketplace.repository;

import com.portfolio.marketplace.domain.OutboxEventEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM OutboxEventEntity e WHERE e.status = 'PENDING' ORDER BY e.createdAt ASC, e.id ASC")
    List<OutboxEventEntity> findPendingForUpdate(Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM OutboxEventEntity e WHERE e.status = 'DEAD_LETTER' ORDER BY e.createdAt ASC, e.id ASC")
    List<OutboxEventEntity> findDeadLettersForUpdate();

    List<OutboxEventEntity> findTop50ByOrderByCreatedAtDescIdDesc();
}
