package com.portfolio.marketplace.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "sellers")
public class SellerEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "seller_code", nullable = false, unique = true, length = 64)
    private String sellerCode;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(name = "commission_bps", nullable = false)
    private int commissionBps;

    @Column(name = "available_balance_cents", nullable = false)
    private long availableBalanceCents;

    @Column(name = "total_settled_cents", nullable = false)
    private long totalSettledCents;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public SellerEntity() {}

    public SellerEntity(String sellerCode, String name, int commissionBps, Instant now) {
        this.sellerCode = sellerCode;
        this.name = name;
        this.commissionBps = commissionBps;
        this.availableBalanceCents = 0L;
        this.totalSettledCents = 0L;
        this.active = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public Long getId() { return id; }
    public String getSellerCode() { return sellerCode; }
    public String getName() { return name; }
    public int getCommissionBps() { return commissionBps; }
    public long getAvailableBalanceCents() { return availableBalanceCents; }
    public long getTotalSettledCents() { return totalSettledCents; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void credit(long cents, Instant now) {
        this.availableBalanceCents = Math.addExact(this.availableBalanceCents, cents);
        this.updatedAt = now;
    }

    public void debit(long cents, Instant now) {
        this.availableBalanceCents = Math.subtractExact(this.availableBalanceCents, cents);
        this.updatedAt = now;
    }

    public void settle(long payoutCents, Instant now) {
        this.availableBalanceCents = Math.subtractExact(this.availableBalanceCents, payoutCents);
        this.totalSettledCents = Math.addExact(this.totalSettledCents, payoutCents);
        this.updatedAt = now;
    }
}
