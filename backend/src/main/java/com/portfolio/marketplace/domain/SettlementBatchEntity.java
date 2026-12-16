package com.portfolio.marketplace.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "settlement_batches")
public class SettlementBatchEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_code", nullable = false, unique = true, length = 64)
    private String batchCode;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "total_payout_cents", nullable = false)
    private long totalPayoutCents;

    @Column(name = "seller_count", nullable = false)
    private int sellerCount;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public SettlementBatchEntity() {}

    public SettlementBatchEntity(String batchCode, String idempotencyKey, String requestHash, String currency,
                                 long totalPayoutCents, int sellerCount, Instant createdAt) {
        this.batchCode = batchCode;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.currency = currency;
        this.totalPayoutCents = totalPayoutCents;
        this.sellerCount = sellerCount;
        this.status = "COMPLETED";
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getBatchCode() { return batchCode; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public String getCurrency() { return currency; }
    public long getTotalPayoutCents() { return totalPayoutCents; }
    public int getSellerCount() { return sellerCount; }
    public String getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
