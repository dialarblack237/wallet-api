package com.example.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.example.wallet.config.WalletProperties;
import com.example.wallet.domain.Account;
import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import com.example.wallet.dto.StatementDtos.ReconciliationReport;
import com.example.wallet.repository.AccountRepository;
import com.example.wallet.repository.LedgerEntryRepository;
import com.example.wallet.support.TestData;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReconciliationServiceTest {

    private static final Instant NOW = Instant.parse("2026-04-01T00:00:00Z");

    @Mock AccountRepository accounts;
    @Mock LedgerEntryRepository entries;

    private ReconciliationService service;
    private User alice;

    @BeforeEach
    void setUp() {
        WalletProperties props = new WalletProperties(null, null, null, 0, 0, 0);
        service = new ReconciliationService(accounts, entries,
                new BusinessCalendar(Clock.fixed(NOW, ZoneOffset.UTC), props));
        alice = TestData.user(2, "alice@x.com", Role.USER);
    }

    private List<Object[]> rows(Object[]... r) {
        return new ArrayList<>(List.of(r));
    }

    @Test
    void consistentWhenEveryBalanceMatchesLedger() {
        when(entries.netByAccount()).thenReturn(rows(new Object[]{1L, 500L}, new Object[]{2L, 0L}));
        when(accounts.findAll()).thenReturn(List.of(
                TestData.account(1, alice, "XAF", 500), TestData.account(2, alice, "EUR", 0)));

        ReconciliationReport r = service.check();

        assertThat(r.consistent()).isTrue();
        assertThat(r.accountsChecked()).isEqualTo(2);
        assertThat(r.mismatches()).isEmpty();
        assertThat(r.checkedAt()).isEqualTo(NOW);
    }

    @Test
    void accountWithoutEntriesAndZeroBalanceIsConsistent() {
        when(entries.netByAccount()).thenReturn(List.of());
        when(accounts.findAll()).thenReturn(List.of(TestData.account(1, alice, "XAF", 0)));
        assertThat(service.check().consistent()).isTrue();
    }

    @Test
    void accountWithBalanceButNoEntriesIsAMismatch() {
        when(entries.netByAccount()).thenReturn(List.of());
        when(accounts.findAll()).thenReturn(List.of(TestData.account(1, alice, "XAF", 40)));

        ReconciliationReport r = service.check();

        assertThat(r.consistent()).isFalse();
        assertThat(r.mismatches()).hasSize(1);
        assertThat(r.mismatches().get(0).accountId()).isEqualTo(1L);
        assertThat(r.mismatches().get(0).balance()).isEqualTo(40);
        assertThat(r.mismatches().get(0).ledgerSum()).isZero();
        assertThat(r.mismatches().get(0).difference()).isEqualTo(40);
    }

    @Test
    void differenceIsBalanceMinusLedgerSum() {
        when(entries.netByAccount()).thenReturn(rows(new Object[]{1L, 900L}));
        when(accounts.findAll()).thenReturn(List.of(TestData.account(1, alice, "XAF", 700)));
        assertThat(service.check().mismatches().get(0).difference()).isEqualTo(-200);
    }

    @Test
    void onlyBrokenAccountsAreReported() {
        when(entries.netByAccount()).thenReturn(rows(new Object[]{1L, 100L}, new Object[]{2L, 100L}));
        when(accounts.findAll()).thenReturn(List.of(
                TestData.account(1, alice, "XAF", 100), TestData.account(2, alice, "EUR", 101)));
        ReconciliationReport r = service.check();
        assertThat(r.accountsChecked()).isEqualTo(2);
        assertThat(r.mismatches()).extracting(m -> m.accountId()).containsExactly(2L);
        assertThat(r.mismatches().get(0).currency()).isEqualTo("EUR");
    }

    @Test
    void numericRowTypesOtherThanLongAreAccepted() {
        when(entries.netByAccount()).thenReturn(rows(new Object[]{1, java.math.BigDecimal.valueOf(25)}));
        when(accounts.findAll()).thenReturn(List.of(TestData.account(1, alice, "XAF", 25)));
        assertThat(service.check().consistent()).isTrue();
    }

    @Test
    void noAccountsIsConsistent() {
        when(entries.netByAccount()).thenReturn(List.of());
        when(accounts.findAll()).thenReturn(List.of());
        ReconciliationReport r = service.check();
        assertThat(r.consistent()).isTrue();
        assertThat(r.accountsChecked()).isZero();
    }
}
