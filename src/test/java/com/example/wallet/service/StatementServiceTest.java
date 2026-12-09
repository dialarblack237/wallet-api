package com.example.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.wallet.config.WalletProperties;
import com.example.wallet.domain.Account;
import com.example.wallet.domain.EntryDirection;
import com.example.wallet.domain.LedgerEntry;
import com.example.wallet.domain.Role;
import com.example.wallet.domain.TransactionType;
import com.example.wallet.domain.User;
import com.example.wallet.domain.WalletTransaction;
import com.example.wallet.dto.StatementDtos.StatementResponse;
import com.example.wallet.exception.BadRequestException;
import com.example.wallet.exception.ResourceNotFoundException;
import com.example.wallet.repository.AccountRepository;
import com.example.wallet.repository.LedgerEntryRepository;
import com.example.wallet.support.TestData;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StatementServiceTest {

    // Douala = UTC+1: 2026-03-01 starts at 2026-02-28T23:00Z, 2026-03-31 ends (exclusive) at 2026-03-31T23:00Z
    private static final Instant START = Instant.parse("2026-02-28T23:00:00Z");
    private static final Instant END = Instant.parse("2026-03-31T23:00:00Z");
    private static final LocalDate FROM = LocalDate.of(2026, 3, 1);
    private static final LocalDate TO = LocalDate.of(2026, 3, 31);

    @Mock AccountRepository accounts;
    @Mock LedgerEntryRepository entries;

    private StatementService service;
    private User alice;
    private Account acc;
    private final Pageable pageable = PageRequest.of(0, 20);

    @BeforeEach
    void setUp() {
        WalletProperties props = new WalletProperties("Africa/Douala", "XAF", null, 0, 0, 0);
        BusinessCalendar cal = new BusinessCalendar(
                Clock.fixed(Instant.parse("2026-04-01T00:00:00Z"), ZoneOffset.UTC), props);
        service = new StatementService(accounts, entries, cal);
        alice = TestData.user(2, "alice@x.com", Role.USER);
        acc = TestData.account(10, alice, "XAF", 0);
        when(accounts.findById(10L)).thenReturn(Optional.of(acc));
        when(entries.findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));
    }

    private LedgerEntry entry(long id, EntryDirection dir, long amount, long after) {
        WalletTransaction tx = TestData.withId(new WalletTransaction(TransactionType.DEPOSIT, amount, "XAF", null,
                acc, null, "k" + id, "h", 1L, null, START), 500 + id);
        return TestData.withId(new LedgerEntry(tx, acc, dir, amount, after, START.plusSeconds(id)), id);
    }

    @Test
    void closingBalanceIsOpeningPlusCreditsMinusDebits() {
        when(entries.findFirstByAccountIdAndCreatedAtLessThanOrderByIdDesc(10L, START))
                .thenReturn(Optional.of(entry(1, EntryDirection.CREDIT, 1_000, 1_000)));
        when(entries.sumBetween(10L, EntryDirection.CREDIT, START, END)).thenReturn(700L);
        when(entries.sumBetween(10L, EntryDirection.DEBIT, START, END)).thenReturn(250L);

        StatementResponse s = service.statement(alice, 10L, FROM, TO, pageable);

        assertThat(s.openingBalance()).isEqualTo(1_000);
        assertThat(s.totalCredits()).isEqualTo(700);
        assertThat(s.totalDebits()).isEqualTo(250);
        assertThat(s.closingBalance()).isEqualTo(1_450);
        assertThat(s.accountId()).isEqualTo(10L);
        assertThat(s.currency()).isEqualTo("XAF");
        assertThat(s.from()).isEqualTo(FROM);
        assertThat(s.to()).isEqualTo(TO);
    }

    @Test
    void openingBalanceIsZeroWithoutPriorEntries() {
        when(entries.findFirstByAccountIdAndCreatedAtLessThanOrderByIdDesc(10L, START)).thenReturn(Optional.empty());
        when(entries.sumBetween(10L, EntryDirection.CREDIT, START, END)).thenReturn(300L);
        when(entries.sumBetween(10L, EntryDirection.DEBIT, START, END)).thenReturn(0L);
        StatementResponse s = service.statement(alice, 10L, FROM, TO, pageable);
        assertThat(s.openingBalance()).isZero();
        assertThat(s.closingBalance()).isEqualTo(300);
    }

    @Test
    void emptyRangeKeepsOpeningAsClosing() {
        when(entries.findFirstByAccountIdAndCreatedAtLessThanOrderByIdDesc(10L, START))
                .thenReturn(Optional.of(entry(1, EntryDirection.CREDIT, 800, 800)));
        StatementResponse s = service.statement(alice, 10L, FROM, TO, pageable);
        assertThat(s.closingBalance()).isEqualTo(800);
        assertThat(s.entries().content()).isEmpty();
    }

    @Test
    void entriesPageIsMapped() {
        LedgerEntry e = entry(2, EntryDirection.CREDIT, 100, 100);
        when(entries.findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(10L, START, END, pageable))
                .thenReturn(new PageImpl<>(List.of(e), pageable, 1));
        StatementResponse s = service.statement(alice, 10L, FROM, TO, pageable);
        assertThat(s.entries().content()).hasSize(1);
        assertThat(s.entries().content().get(0).transactionId()).isEqualTo(502L);
        assertThat(s.entries().content().get(0).balanceAfter()).isEqualTo(100);
        assertThat(s.entries().totalElements()).isEqualTo(1);
    }

    @Test
    void queriesUseLocalDayBoundaries() {
        service.statement(alice, 10L, FROM, TO, pageable);
        verify(entries).sumBetween(10L, EntryDirection.CREDIT, START, END);
        verify(entries).sumBetween(10L, EntryDirection.DEBIT, START, END);
        verify(entries).findFirstByAccountIdAndCreatedAtLessThanOrderByIdDesc(10L, START);
    }

    @Test
    void sameDayRangeIsAllowed() {
        StatementResponse s = service.statement(alice, 10L, FROM, FROM, pageable);
        assertThat(s.from()).isEqualTo(s.to());
    }

    @Test
    void missingDatesAreBadRequest() {
        assertThatThrownBy(() -> service.statement(alice, 10L, null, TO, pageable)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.statement(alice, 10L, FROM, null, pageable)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void reversedRangeIsBadRequest() {
        assertThatThrownBy(() -> service.statement(alice, 10L, TO, FROM, pageable)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void unknownAccountIs404() {
        when(accounts.findById(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.statement(alice, 99L, FROM, TO, pageable)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void otherUsersAccountIs404() {
        User bob = TestData.user(3, "bob@x.com", Role.USER);
        assertThatThrownBy(() -> service.statement(bob, 10L, FROM, TO, pageable)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void adminCanReadAnyStatement() {
        User admin = TestData.user(1, "admin@x.com", Role.ADMIN);
        assertThat(service.statement(admin, 10L, FROM, TO, pageable).accountId()).isEqualTo(10L);
    }
}
