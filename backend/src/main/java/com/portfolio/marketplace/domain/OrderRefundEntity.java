package com.portfolio.marketplace.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "order_refunds")
public class OrderRefundEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "refund_code", nullable = false, unique = true, length = 64)
    private String refundCode;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "order_item_id", nullable = false)
    private Long orderItemId;

    @Column(name = "seller_code", nullable = false, length = 64)
    private String sellerCode;

    @Column(name = "refund_gross_cents", nullable = false)
    private long refundGrossCents;

    @Column(name = "refund_platform_fee_cents", nullable = false)
    private long refundPlatformFeeCents;

    @Column(name = "refund_seller_net_cents", nullable = false)
    private long refundSellerNetCents;

    @Column(nullable = false, length = 300)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public OrderRefundEntity() {}

    public OrderRefundEntity(String refundCode, String idempotencyKey, String requestHash, Long orderId,
                             Long orderItemId, String sellerCode, long refundGrossCents,
                             long refundPlatformFeeCents, long refundSellerNetCents, String reason, Instant createdAt) {
        this.refundCode = refundCode;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.orderId = orderId;
        this.orderItemId = orderItemId;
        this.sellerCode = sellerCode;
        this.refundGrossCents = refundGrossCents;
        this.refundPlatformFeeCents = refundPlatformFeeCents;
        this.refundSellerNetCents = refundSellerNetCents;
        this.reason = reason;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getRefundCode() { return refundCode; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public Long getOrderId() { return orderId; }
    public Long getOrderItemId() { return orderItemId; }
    public String getSellerCode() { return sellerCode; }
    public long getRefundGrossCents() { return refundGrossCents; }
    public long getRefundPlatformFeeCents() { return refundPlatformFeeCents; }
    public long getRefundSellerNetCents() { return refundSellerNetCents; }
    public String getReason() { return reason; }
    public Instant getCreatedAt() { return createdAt; }
}
