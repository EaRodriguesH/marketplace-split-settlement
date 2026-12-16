package com.portfolio.marketplace.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "order_split_items")
public class OrderSplitItemEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "seller_id", nullable = false)
    private Long sellerId;

    @Column(name = "seller_code", nullable = false, length = 64)
    private String sellerCode;

    @Column(nullable = false, length = 240)
    private String description;

    @Column(name = "commission_bps", nullable = false)
    private int commissionBps;

    @Column(name = "gross_amount_cents", nullable = false)
    private long grossAmountCents;

    @Column(name = "platform_fee_cents", nullable = false)
    private long platformFeeCents;

    @Column(name = "seller_net_cents", nullable = false)
    private long sellerNetCents;

    @Column(name = "refunded_gross_cents", nullable = false)
    private long refundedGrossCents;

    @Column(name = "refunded_platform_fee_cents", nullable = false)
    private long refundedPlatformFeeCents;

    @Column(name = "refunded_seller_net_cents", nullable = false)
    private long refundedSellerNetCents;

    public OrderSplitItemEntity() {}

    public OrderSplitItemEntity(Long orderId, Long sellerId, String sellerCode, String description,
                                int commissionBps, long grossAmountCents, long platformFeeCents, long sellerNetCents) {
        this.orderId = orderId;
        this.sellerId = sellerId;
        this.sellerCode = sellerCode;
        this.description = description;
        this.commissionBps = commissionBps;
        this.grossAmountCents = grossAmountCents;
        this.platformFeeCents = platformFeeCents;
        this.sellerNetCents = sellerNetCents;
    }

    public Long getId() { return id; }
    public Long getOrderId() { return orderId; }
    public Long getSellerId() { return sellerId; }
    public String getSellerCode() { return sellerCode; }
    public String getDescription() { return description; }
    public int getCommissionBps() { return commissionBps; }
    public long getGrossAmountCents() { return grossAmountCents; }
    public long getPlatformFeeCents() { return platformFeeCents; }
    public long getSellerNetCents() { return sellerNetCents; }
    public long getRefundedGrossCents() { return refundedGrossCents; }
    public long getRefundedPlatformFeeCents() { return refundedPlatformFeeCents; }
    public long getRefundedSellerNetCents() { return refundedSellerNetCents; }

    public long remainingGrossCents() { return grossAmountCents - refundedGrossCents; }
    public long remainingPlatformFeeCents() { return platformFeeCents - refundedPlatformFeeCents; }
    public long remainingSellerNetCents() { return sellerNetCents - refundedSellerNetCents; }

    public void applyRefund(long gross, long fee, long net) {
        this.refundedGrossCents = Math.addExact(this.refundedGrossCents, gross);
        this.refundedPlatformFeeCents = Math.addExact(this.refundedPlatformFeeCents, fee);
        this.refundedSellerNetCents = Math.addExact(this.refundedSellerNetCents, net);
    }
}
