package com.example.wallet.domain;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * One business operation. It is written once; the only later change is COMPLETED to REVERSED.
 * userId is the initiator, and (userId, idempotencyKey) is unique so a retry finds this row.
 */
@Entity
@Table(name = "wallet_transactions")
public class WalletTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "tx_type", nullable = false, length = 20, updatable = false)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TransactionStatus status;

    @Column(name = "amount", nullable = false, updatable = false)
    private long amount;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_account_id", updatable = false)
    private Account sourceAccount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "destination_account_id", updatable = false)
    private Account destinationAccount;

    @Column(name = "description", length = 200, updatable = false)
    private String description;

    @Column(name = "idempotency_key", nullable = false, length = 100, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64, updatable = false)
    private String requestHash;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "reversal_of_id", updatable = false)
    private Long reversalOfId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected WalletTransaction() {
    }

    public WalletTransaction(TransactionType type, long amount, String currency,
                             Account sourceAccount, Account destinationAccount,
                             String description, String idempotencyKey, String requestHash,
                             Long userId, Long reversalOfId, Instant createdAt) {
        this.type = type;
        this.status = TransactionStatus.COMPLETED;
        this.amount = amount;
        this.currency = currency;
        this.sourceAccount = sourceAccount;
        this.destinationAccount = destinationAccount;
        this.description = description;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.userId = userId;
        this.reversalOfId = reversalOfId;
        this.createdAt = createdAt;
    }

    public void markReversed() {
        this.status = TransactionStatus.REVERSED;
    }

    public Long getId() { return id; }
    public TransactionType getType() { return type; }
    public TransactionStatus getStatus() { return status; }
    public long getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public Account getSourceAccount() { return sourceAccount; }
    public Account getDestinationAccount() { return destinationAccount; }
    public String getDescription() { return description; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public Long getUserId() { return userId; }
    public Long getReversalOfId() { return reversalOfId; }
    public Instant getCreatedAt() { return createdAt; }
}
