package com.portfolio.marketplace.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "marketplace_orders")
public class MarketplaceOrderEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_code", nullable = false, unique = true, length = 64)
    private String orderCode;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "buyer_id", nullable = false, length = 64)
    private String buyerId;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "total_gross_cents", nullable = false)
    private long totalGrossCents;

    @Column(name = "total_platform_fee_cents", nullable = false)
    private long totalPlatformFeeCents;

    @Column(name = "total_seller_net_cents", nullable = false)
    private long totalSellerNetCents;

    @Column(name = "total_refunded_cents", nullable = false)
    private long totalRefundedCents;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public MarketplaceOrderEntity() {}

    public MarketplaceOrderEntity(String orderCode, String idempotencyKey, String requestHash, String buyerId,
                                  String currency, long totalGrossCents, long totalPlatformFeeCents,
                                  long totalSellerNetCents, Instant now) {
        this.orderCode = orderCode;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.buyerId = buyerId;
        this.currency = currency;
        this.totalGrossCents = totalGrossCents;
        this.totalPlatformFeeCents = totalPlatformFeeCents;
        this.totalSellerNetCents = totalSellerNetCents;
        this.totalRefundedCents = 0L;
        this.status = "CAPTURED";
        this.createdAt = now;
        this.updatedAt = now;
    }

    public Long getId() { return id; }
    public String getOrderCode() { return orderCode; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public String getBuyerId() { return buyerId; }
    public String getCurrency() { return currency; }
    public long getTotalGrossCents() { return totalGrossCents; }
    public long getTotalPlatformFeeCents() { return totalPlatformFeeCents; }
    public long getTotalSellerNetCents() { return totalSellerNetCents; }
    public long getTotalRefundedCents() { return totalRefundedCents; }
    public String getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void recordRefund(long refundGrossCents, Instant now) {
        this.totalRefundedCents = Math.addExact(this.totalRefundedCents, refundGrossCents);
        this.status = this.totalRefundedCents == this.totalGrossCents ? "FULLY_REFUNDED" : "PARTIALLY_REFUNDED";
        this.updatedAt = now;
    }
}
