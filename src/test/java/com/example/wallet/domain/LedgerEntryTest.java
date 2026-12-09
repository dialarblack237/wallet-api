package com.example.wallet.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class LedgerEntryTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    @Test
    void constructorStoresAllFields() {
        Account acc = new Account(new User("a@x.com", "pw", "A"), "XAF");
        WalletTransaction tx = new WalletTransaction(TransactionType.DEPOSIT, 100, "XAF", null, acc,
                "d", "k", "h", 1L, null, NOW);
        LedgerEntry e = new LedgerEntry(tx, acc, EntryDirection.CREDIT, 100, 100, NOW);

        assertThat(e.getTransaction()).isSameAs(tx);
        assertThat(e.getAccount()).isSameAs(acc);
        assertThat(e.getDirection()).isEqualTo(EntryDirection.CREDIT);
        assertThat(e.getAmount()).isEqualTo(100);
        assertThat(e.getBalanceAfter()).isEqualTo(100);
        assertThat(e.getCreatedAt()).isEqualTo(NOW);
        assertThat(e.getId()).isNull();
    }

    @Test
    void entriesOfATransferBalanceToZero() {
        User u = new User("a@x.com", "pw", "A");
        Account a = new Account(u, "XAF");
        Account b = new Account(u, "XAF");
        a.credit(300);
        WalletTransaction tx = new WalletTransaction(TransactionType.TRANSFER, 120, "XAF", a, b,
                null, "k", "h", 1L, null, NOW);
        a.debit(120);
        b.credit(120);
        LedgerEntry out = new LedgerEntry(tx, a, EntryDirection.DEBIT, 120, a.getBalance(), NOW);
        LedgerEntry in = new LedgerEntry(tx, b, EntryDirection.CREDIT, 120, b.getBalance(), NOW);

        long signed = signed(out) + signed(in);
        assertThat(signed).isZero();
        assertThat(out.getBalanceAfter()).isEqualTo(180);
        assertThat(in.getBalanceAfter()).isEqualTo(120);
    }

    private static long signed(LedgerEntry e) {
        return e.getDirection() == EntryDirection.CREDIT ? e.getAmount() : -e.getAmount();
    }
}
