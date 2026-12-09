package com.example.wallet.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class WalletTransactionTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    private WalletTransaction deposit() {
        Account acc = new Account(new User("a@x.com", "pw", "A"), "XAF");
        return new WalletTransaction(TransactionType.DEPOSIT, 500, "XAF", null, acc,
                "salary", "key-1", "hash", 7L, null, NOW);
    }

    @Test
    void newTransactionIsCompleted() {
        WalletTransaction tx = deposit();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.COMPLETED);
    }

    @Test
    void constructorStoresFields() {
        WalletTransaction tx = deposit();
        assertThat(tx.getType()).isEqualTo(TransactionType.DEPOSIT);
        assertThat(tx.getAmount()).isEqualTo(500);
        assertThat(tx.getCurrency()).isEqualTo("XAF");
        assertThat(tx.getSourceAccount()).isNull();
        assertThat(tx.getDestinationAccount()).isNotNull();
        assertThat(tx.getDescription()).isEqualTo("salary");
        assertThat(tx.getIdempotencyKey()).isEqualTo("key-1");
        assertThat(tx.getRequestHash()).isEqualTo("hash");
        assertThat(tx.getUserId()).isEqualTo(7L);
        assertThat(tx.getReversalOfId()).isNull();
        assertThat(tx.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void markReversedChangesStatusOnly() {
        WalletTransaction tx = deposit();
        tx.markReversed();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.REVERSED);
        assertThat(tx.getAmount()).isEqualTo(500);
    }

    @Test
    void markReversedIsIdempotent() {
        WalletTransaction tx = deposit();
        tx.markReversed();
        tx.markReversed();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.REVERSED);
    }

    @Test
    void reversalKeepsLinkToOriginal() {
        WalletTransaction rev = new WalletTransaction(TransactionType.REVERSAL, 500, "XAF", null, null,
                "reason", "k2", "h2", 1L, 42L, NOW);
        assertThat(rev.getReversalOfId()).isEqualTo(42L);
        assertThat(rev.getType()).isEqualTo(TransactionType.REVERSAL);
    }
}
