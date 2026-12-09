package com.example.wallet.domain;

import com.example.wallet.exception.BusinessRuleException;
import com.example.wallet.exception.InsufficientFundsException;
import jakarta.persistence.*;

/**
 * A wallet: one per user per currency. The balance is an integer count of minor units and changes
 * only through credit/debit, always together with a LedgerEntry written by the service.
 * @Version guards against lost updates; the service also takes a pessimistic row lock.
 */
@Entity
@Table(name = "accounts")
public class Account extends Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User owner;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "balance", nullable = false)
    private long balance;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private AccountStatus status = AccountStatus.ACTIVE;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Account() {
    }

    public Account(User owner, String currency) {
        this.owner = owner;
        this.currency = currency;
    }

    /** Adds money. The caller has already checked the account state. */
    public void credit(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        this.balance = Math.addExact(this.balance, amount);
    }

    /** Removes money; the balance can never become negative. */
    public void debit(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (amount > balance) {
            throw new InsufficientFundsException("insufficient funds");
        }
        this.balance -= amount;
    }

    public void freeze() {
        if (status != AccountStatus.ACTIVE) {
            throw new BusinessRuleException("only an ACTIVE account can be frozen");
        }
        this.status = AccountStatus.FROZEN;
    }

    public void unfreeze() {
        if (status != AccountStatus.FROZEN) {
            throw new BusinessRuleException("only a FROZEN account can be unfrozen");
        }
        this.status = AccountStatus.ACTIVE;
    }

    public void close() {
        if (status == AccountStatus.CLOSED) {
            throw new BusinessRuleException("account is already closed");
        }
        if (balance != 0) {
            throw new BusinessRuleException("an account can only be closed when its balance is 0");
        }
        this.status = AccountStatus.CLOSED;
    }

    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public String getCurrency() { return currency; }
    public long getBalance() { return balance; }
    public AccountStatus getStatus() { return status; }
    public long getVersion() { return version; }
}
