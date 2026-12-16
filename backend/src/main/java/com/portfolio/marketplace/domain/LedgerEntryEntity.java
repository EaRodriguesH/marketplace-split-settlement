package com.portfolio.marketplace.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "ledger_entries")
public class LedgerEntryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_ref", nullable = false, length = 64)
    private String transactionRef;

    @Column(name = "account_code", nullable = false, length = 128)
    private String accountCode;

    @Column(name = "entry_type", nullable = false, length = 16)
    private String entryType;

    @Column(name = "amount_cents", nullable = false)
    private long amountCents;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, length = 300)
    private String description;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public LedgerEntryEntity() {}

    public LedgerEntryEntity(String transactionRef, String accountCode, String entryType,
                             long amountCents, String currency, String description, Instant createdAt) {
        this.transactionRef = transactionRef;
        this.accountCode = accountCode;
        this.entryType = entryType;
        this.amountCents = amountCents;
        this.currency = currency;
        this.description = description;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getTransactionRef() { return transactionRef; }
    public String getAccountCode() { return accountCode; }
    public String getEntryType() { return entryType; }
    public long getAmountCents() { return amountCents; }
    public String getCurrency() { return currency; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
}
