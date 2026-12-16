package com.portfolio.marketplace.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "settlement_payouts")
public class SettlementPayoutEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id", nullable = false)
    private Long batchId;

    @Column(name = "seller_id", nullable = false)
    private Long sellerId;

    @Column(name = "seller_code", nullable = false, length = 64)
    private String sellerCode;

    @Column(name = "payout_amount_cents", nullable = false)
    private long payoutAmountCents;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public SettlementPayoutEntity() {}

    public SettlementPayoutEntity(Long batchId, Long sellerId, String sellerCode, long payoutAmountCents, Instant createdAt) {
        this.batchId = batchId;
        this.sellerId = sellerId;
        this.sellerCode = sellerCode;
        this.payoutAmountCents = payoutAmountCents;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public Long getBatchId() { return batchId; }
    public Long getSellerId() { return sellerId; }
    public String getSellerCode() { return sellerCode; }
    public long getPayoutAmountCents() { return payoutAmountCents; }
    public Instant getCreatedAt() { return createdAt; }
}
