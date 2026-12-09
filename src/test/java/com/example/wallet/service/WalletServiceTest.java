package com.example.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.wallet.config.WalletProperties;
import com.example.wallet.domain.Account;
import com.example.wallet.domain.EntryDirection;
import com.example.wallet.domain.LedgerEntry;
import com.example.wallet.domain.Role;
import com.example.wallet.domain.TransactionStatus;
import com.example.wallet.domain.TransactionType;
import com.example.wallet.domain.User;
import com.example.wallet.domain.WalletTransaction;
import com.example.wallet.dto.PageResponse;
import com.example.wallet.dto.TransactionDtos.DepositRequest;
import com.example.wallet.dto.TransactionDtos.OperationResult;
import com.example.wallet.dto.TransactionDtos.TransactionResponse;
import com.example.wallet.dto.TransactionDtos.TransferRequest;
import com.example.wallet.dto.TransactionDtos.WithdrawRequest;
import com.example.wallet.exception.BadRequestException;
import com.example.wallet.exception.BusinessRuleException;
import com.example.wallet.exception.ConflictException;
import com.example.wallet.exception.ForbiddenException;
import com.example.wallet.exception.IdempotencyConflictException;
import com.example.wallet.exception.InsufficientFundsException;
import com.example.wallet.exception.ResourceNotFoundException;
import com.example.wallet.repository.AccountRepository;
import com.example.wallet.repository.LedgerEntryRepository;
import com.example.wallet.repository.WalletTransactionRepository;
import com.example.wallet.support.TestData;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WalletServiceTest {

    private static final Instant NOW = Instant.parse("2026-03-10T10:00:00Z");

    @Mock AccountRepository accounts;
    @Mock WalletTransactionRepository transactions;
    @Mock LedgerEntryRepository entries;

    private WalletService service;
    private User admin;
    private User alice;
    private User bob;
    private Account aliceAcc;
    private Account bobAcc;
    private final List<LedgerEntry> savedEntries = new ArrayList<>();
    private long nextTxId = 100;

    @BeforeEach
    void setUp() {
        WalletProperties props = new WalletProperties("Africa/Douala", "XAF", List.of("XAF", "EUR"),
                100, 1_000_000, 2_000_000);
        BusinessCalendar calendar = new BusinessCalendar(Clock.fixed(NOW, ZoneOffset.UTC), props);
        service = new WalletService(accounts, transactions, entries, props, calendar);

        admin = TestData.user(1, "admin@x.com", Role.ADMIN);
        alice = TestData.user(2, "alice@x.com", Role.USER);
        bob = TestData.user(3, "bob@x.com", Role.USER);
        aliceAcc = TestData.account(10, alice, "XAF", 10_000);
        bobAcc = TestData.account(20, bob, "XAF", 500);
        register(aliceAcc);
        register(bobAcc);

        lenient().when(transactions.saveAndFlush(any(WalletTransaction.class))).thenAnswer(inv -> {
            WalletTransaction t = inv.getArgument(0);
            TestData.withId(t, nextTxId++);
            return t;
        });
        lenient().when(transactions.save(any(WalletTransaction.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(entries.save(any(LedgerEntry.class))).thenAnswer(inv -> {
            LedgerEntry e = inv.getArgument(0);
            savedEntries.add(e);
            return e;
        });
        lenient().when(transactions.sumSentBetween(anyLong(), any(), any(), any(), any())).thenReturn(0L);
    }

    private void register(Account a) {
        when(accounts.findByIdForUpdate(a.getId())).thenReturn(Optional.of(a));
    }

    private static long signedSum(List<LedgerEntry> list) {
        return list.stream()
                .mapToLong(e -> e.getDirection() == EntryDirection.CREDIT ? e.getAmount() : -e.getAmount())
                .sum();
    }

    private TransferRequest transferReq(long amount) {
        return new TransferRequest(10L, 20L, amount, "XAF", "rent");
    }

    // ---------------- deposit ----------------

    @Test
    void depositCreditsAccountAndWritesOneLedgerEntry() {
        OperationResult r = service.deposit(admin, "k1", new DepositRequest(10L, 2_500, "XAF", "top up"));

        assertThat(r.replayed()).isFalse();
        assertThat(r.transaction().type()).isEqualTo(TransactionType.DEPOSIT);
        assertThat(r.transaction().status()).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(r.transaction().destinationAccountId()).isEqualTo(10L);
        assertThat(r.transaction().sourceAccountId()).isNull();
        assertThat(aliceAcc.getBalance()).isEqualTo(12_500);
        assertThat(savedEntries).hasSize(1);
        LedgerEntry e = savedEntries.get(0);
        assertThat(e.getDirection()).isEqualTo(EntryDirection.CREDIT);
        assertThat(e.getAmount()).isEqualTo(2_500);
        assertThat(e.getBalanceAfter()).isEqualTo(12_500);
        assertThat(e.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void depositByNonAdminIsForbidden() {
        assertThatThrownBy(() -> service.deposit(alice, "k1", new DepositRequest(10L, 1_000, "XAF", null)))
                .isInstanceOf(ForbiddenException.class);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
        verify(transactions, never()).saveAndFlush(any());
    }

    @Test
    void depositRequiresIdempotencyKey() {
        DepositRequest req = new DepositRequest(10L, 1_000, "XAF", null);
        assertThatThrownBy(() -> service.deposit(admin, null, req)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.deposit(admin, "  ", req)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void depositRejectsMalformedKey() {
        DepositRequest req = new DepositRequest(10L, 1_000, "XAF", null);
        assertThatThrownBy(() -> service.deposit(admin, "bad key!", req)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.deposit(admin, "x".repeat(101), req)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void depositBelowMinimumIsBusinessRuleViolation() {
        assertThatThrownBy(() -> service.deposit(admin, "k", new DepositRequest(10L, 99, "XAF", null)))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("minimum");
    }

    @Test
    void depositAboveMaximumIsBusinessRuleViolation() {
        assertThatThrownBy(() -> service.deposit(admin, "k", new DepositRequest(10L, 1_000_001, "XAF", null)))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("maximum");
    }

    @Test
    void depositAtExactBoundsIsAccepted() {
        service.deposit(admin, "k-min", new DepositRequest(10L, 100, "XAF", null));
        service.deposit(admin, "k-max", new DepositRequest(10L, 1_000_000, "XAF", null));
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000 + 100 + 1_000_000);
    }

    @Test
    void depositNonPositiveAmountIsBadRequest() {
        assertThatThrownBy(() -> service.deposit(admin, "k", new DepositRequest(10L, 0, "XAF", null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.deposit(admin, "k", new DepositRequest(10L, -5, "XAF", null)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void depositToUnknownAccountIs404() {
        when(accounts.findByIdForUpdate(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.deposit(admin, "k", new DepositRequest(99L, 1_000, "XAF", null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void depositToFrozenAccountIsRejected() {
        aliceAcc.freeze();
        assertThatThrownBy(() -> service.deposit(admin, "k", new DepositRequest(10L, 1_000, "XAF", null)))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("FROZEN");
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
    }

    @Test
    void depositToClosedAccountIsRejected() {
        Account closed = TestData.account(30, alice, "XAF", 0);
        closed.close();
        register(closed);
        assertThatThrownBy(() -> service.deposit(admin, "k", new DepositRequest(30L, 1_000, "XAF", null)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void depositWithWrongCurrencyIsBadRequest() {
        assertThatThrownBy(() -> service.deposit(admin, "k", new DepositRequest(10L, 1_000, "EUR", null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("currency");
    }

    @Test
    void depositCurrencyIsCaseInsensitive() {
        OperationResult r = service.deposit(admin, "k", new DepositRequest(10L, 1_000, "xaf", null));
        assertThat(r.transaction().currency()).isEqualTo("XAF");
    }

    @Test
    void blankDescriptionIsStoredAsNull() {
        OperationResult r = service.deposit(admin, "k", new DepositRequest(10L, 1_000, "XAF", "   "));
        assertThat(r.transaction().description()).isNull();
    }

    @Test
    void depositReplayWithSameKeyAndPayloadReturnsStoredTransaction() {
        WalletTransaction stored = TestData.withId(new WalletTransaction(TransactionType.DEPOSIT, 1_000, "XAF",
                null, aliceAcc, null, "dup", WalletService.fingerprint(TransactionType.DEPOSIT, null, 10L, 1_000,
                "XAF", null), admin.getId(), null, NOW), 55L);
        when(transactions.findByUserIdAndIdempotencyKey(admin.getId(), "dup")).thenReturn(Optional.of(stored));

        OperationResult r = service.deposit(admin, "dup", new DepositRequest(10L, 1_000, "XAF", null));

        assertThat(r.replayed()).isTrue();
        assertThat(r.transaction().id()).isEqualTo(55L);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
        assertThat(savedEntries).isEmpty();
        verify(transactions, never()).saveAndFlush(any());
    }

    @Test
    void depositReplayWithDifferentPayloadIsIdempotencyConflict() {
        WalletTransaction stored = new WalletTransaction(TransactionType.DEPOSIT, 1_000, "XAF", null, aliceAcc,
                null, "dup", WalletService.fingerprint(TransactionType.DEPOSIT, null, 10L, 1_000, "XAF", null),
                admin.getId(), null, NOW);
        when(transactions.findByUserIdAndIdempotencyKey(admin.getId(), "dup")).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> service.deposit(admin, "dup", new DepositRequest(10L, 2_000, "XAF", null)))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
    }

    // ---------------- withdraw ----------------

    @Test
    void withdrawDebitsAccountAndWritesDebitEntry() {
        OperationResult r = service.withdraw(alice, "w1", new WithdrawRequest(10L, 4_000, "XAF", "cash"));

        assertThat(r.transaction().type()).isEqualTo(TransactionType.WITHDRAWAL);
        assertThat(r.transaction().sourceAccountId()).isEqualTo(10L);
        assertThat(r.transaction().destinationAccountId()).isNull();
        assertThat(aliceAcc.getBalance()).isEqualTo(6_000);
        assertThat(savedEntries).hasSize(1);
        assertThat(savedEntries.get(0).getDirection()).isEqualTo(EntryDirection.DEBIT);
        assertThat(savedEntries.get(0).getBalanceAfter()).isEqualTo(6_000);
    }

    @Test
    void withdrawEntireBalanceLeavesZero() {
        service.withdraw(alice, "w1", new WithdrawRequest(10L, 10_000, "XAF", null));
        assertThat(aliceAcc.getBalance()).isZero();
    }

    @Test
    void withdrawMoreThanBalanceFailsAndBalanceUnchanged() {
        assertThatThrownBy(() -> service.withdraw(alice, "w1", new WithdrawRequest(10L, 10_001, "XAF", null)))
                .isInstanceOf(InsufficientFundsException.class);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
        assertThat(aliceAcc.getBalance()).isGreaterThanOrEqualTo(0);
        assertThat(savedEntries).isEmpty();
    }

    @Test
    void withdrawFromSomeoneElsesAccountIsForbidden() {
        assertThatThrownBy(() -> service.withdraw(bob, "w1", new WithdrawRequest(10L, 1_000, "XAF", null)))
                .isInstanceOf(ForbiddenException.class);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
    }

    @Test
    void withdrawFromFrozenAccountIsRejected() {
        aliceAcc.freeze();
        assertThatThrownBy(() -> service.withdraw(alice, "w1", new WithdrawRequest(10L, 1_000, "XAF", null)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void withdrawBelowMinimumIsRejected() {
        assertThatThrownBy(() -> service.withdraw(alice, "w1", new WithdrawRequest(10L, 50, "XAF", null)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void withdrawWithoutKeyIsBadRequest() {
        assertThatThrownBy(() -> service.withdraw(alice, null, new WithdrawRequest(10L, 1_000, "XAF", null)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void withdrawReplayReturnsStoredAndDoesNotDebitTwice() {
        WalletTransaction stored = TestData.withId(new WalletTransaction(TransactionType.WITHDRAWAL, 1_000, "XAF",
                aliceAcc, null, null, "w1", WalletService.fingerprint(TransactionType.WITHDRAWAL, 10L, null,
                1_000, "XAF", null), alice.getId(), null, NOW), 77L);
        when(transactions.findByUserIdAndIdempotencyKey(alice.getId(), "w1")).thenReturn(Optional.of(stored));

        OperationResult r = service.withdraw(alice, "w1", new WithdrawRequest(10L, 1_000, "XAF", null));

        assertThat(r.replayed()).isTrue();
        assertThat(r.transaction().id()).isEqualTo(77L);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
    }

    @Test
    void withdrawKeyReusedWithDifferentAmountConflicts() {
        WalletTransaction stored = new WalletTransaction(TransactionType.WITHDRAWAL, 1_000, "XAF", aliceAcc, null,
                null, "w1", WalletService.fingerprint(TransactionType.WITHDRAWAL, 10L, null, 1_000, "XAF", null),
                alice.getId(), null, NOW);
        when(transactions.findByUserIdAndIdempotencyKey(alice.getId(), "w1")).thenReturn(Optional.of(stored));
        assertThatThrownBy(() -> service.withdraw(alice, "w1", new WithdrawRequest(10L, 1_001, "XAF", null)))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    // ---------------- transfer ----------------

    @Test
    void transferMovesMoneyAndWritesBalancedLedger() {
        OperationResult r = service.transfer(alice, "t1", transferReq(3_000));

        assertThat(r.replayed()).isFalse();
        assertThat(r.transaction().type()).isEqualTo(TransactionType.TRANSFER);
        assertThat(aliceAcc.getBalance()).isEqualTo(7_000);
        assertThat(bobAcc.getBalance()).isEqualTo(3_500);
        assertThat(savedEntries).hasSize(2);
        assertThat(signedSum(savedEntries)).isZero();
        assertThat(savedEntries.get(0).getDirection()).isEqualTo(EntryDirection.DEBIT);
        assertThat(savedEntries.get(0).getAccount()).isSameAs(aliceAcc);
        assertThat(savedEntries.get(0).getBalanceAfter()).isEqualTo(7_000);
        assertThat(savedEntries.get(1).getDirection()).isEqualTo(EntryDirection.CREDIT);
        assertThat(savedEntries.get(1).getBalanceAfter()).isEqualTo(3_500);
    }

    @Test
    void transferConservesTotalMoney() {
        long before = aliceAcc.getBalance() + bobAcc.getBalance();
        service.transfer(alice, "t1", transferReq(1_234));
        assertThat(aliceAcc.getBalance() + bobAcc.getBalance()).isEqualTo(before);
    }

    @Test
    void transferLocksAccountsInAscendingIdOrder() {
        // source id 20 > destination id 10: the lock order must still be 10 then 20
        Account high = TestData.account(20, alice, "XAF", 5_000);
        Account low = TestData.account(10, bob, "XAF", 0);
        register(high);
        register(low);

        service.transfer(alice, "t1", new TransferRequest(20L, 10L, 1_000, "XAF", null));

        InOrder order = inOrder(accounts);
        order.verify(accounts).findByIdForUpdate(10L);
        order.verify(accounts).findByIdForUpdate(20L);
        assertThat(high.getBalance()).isEqualTo(4_000);
        assertThat(low.getBalance()).isEqualTo(1_000);
    }

    @Test
    void transferLockOrderIsTheSameInBothDirections() {
        service.transfer(alice, "t1", transferReq(100));
        service.transfer(bob, "t2", new TransferRequest(20L, 10L, 100, "XAF", null));

        InOrder order = inOrder(accounts);
        order.verify(accounts).findByIdForUpdate(10L);
        order.verify(accounts).findByIdForUpdate(20L);
        order.verify(accounts).findByIdForUpdate(10L);
        order.verify(accounts).findByIdForUpdate(20L);
    }

    @Test
    void transferToSameAccountIsBadRequest() {
        assertThatThrownBy(() -> service.transfer(alice, "t1", new TransferRequest(10L, 10L, 1_000, "XAF", null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("different");
    }

    @Test
    void transferWithInsufficientFundsChangesNothing() {
        assertThatThrownBy(() -> service.transfer(alice, "t1", transferReq(10_001)))
                .isInstanceOf(InsufficientFundsException.class);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
        assertThat(bobAcc.getBalance()).isEqualTo(500);
        assertThat(savedEntries).isEmpty();
    }

    @Test
    void transferOfExactBalanceIsAllowedAndNeverNegative() {
        service.transfer(alice, "t1", transferReq(10_000));
        assertThat(aliceAcc.getBalance()).isZero();
        assertThat(bobAcc.getBalance()).isEqualTo(10_500);
    }

    @Test
    void transferFromAccountYouDoNotOwnIsForbidden() {
        assertThatThrownBy(() -> service.transfer(bob, "t1", transferReq(1_000)))
                .isInstanceOf(ForbiddenException.class);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
    }

    @Test
    void adminCannotTransferFromAnotherUsersAccount() {
        assertThatThrownBy(() -> service.transfer(admin, "t1", transferReq(1_000)))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void transferWithMissingDestinationIs404() {
        when(accounts.findByIdForUpdate(99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.transfer(alice, "t1", new TransferRequest(10L, 99L, 1_000, "XAF", null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void crossCurrencyTransferIsRejected() {
        Account eur = TestData.account(30, bob, "EUR", 0);
        register(eur);
        assertThatThrownBy(() -> service.transfer(alice, "t1", new TransferRequest(10L, 30L, 1_000, "XAF", null)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("cross-currency");
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
    }

    @Test
    void transferWithCurrencyNotMatchingSourceIsRejected() {
        assertThatThrownBy(() -> service.transfer(alice, "t1", new TransferRequest(10L, 20L, 1_000, "EUR", null)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void transferFromFrozenSourceIsRejected() {
        aliceAcc.freeze();
        assertThatThrownBy(() -> service.transfer(alice, "t1", transferReq(1_000)))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("source");
    }

    @Test
    void transferToFrozenDestinationIsRejected() {
        bobAcc.freeze();
        assertThatThrownBy(() -> service.transfer(alice, "t1", transferReq(1_000)))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("destination");
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
    }

    @Test
    void transferBelowMinAndAboveMaxAreRejected() {
        assertThatThrownBy(() -> service.transfer(alice, "t1", transferReq(99)))
                .isInstanceOf(BusinessRuleException.class);
        aliceAcc.credit(5_000_000);
        assertThatThrownBy(() -> service.transfer(alice, "t2", transferReq(1_000_001)))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void transferWithoutKeyIsBadRequest() {
        assertThatThrownBy(() -> service.transfer(alice, null, transferReq(1_000)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void dailyLimitExceededIsRejected() {
        when(transactions.sumSentBetween(eq(10L), eq(TransactionType.TRANSFER), eq(TransactionStatus.COMPLETED),
                any(), any())).thenReturn(1_500_000L);
        aliceAcc.credit(1_000_000);
        assertThatThrownBy(() -> service.transfer(alice, "t1", transferReq(600_000)))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("daily transfer limit");
        assertThat(savedEntries).isEmpty();
    }

    @Test
    void dailyLimitReachedExactlyIsAllowed() {
        when(transactions.sumSentBetween(eq(10L), any(), any(), any(), any())).thenReturn(1_500_000L);
        aliceAcc.credit(1_000_000);
        service.transfer(alice, "t1", transferReq(500_000));
        assertThat(savedEntries).hasSize(2);
    }

    @Test
    void dailyLimitIsComputedOverTheBusinessDay() {
        service.transfer(alice, "t1", transferReq(1_000));
        // NOW is 10:00 UTC = 11:00 in Douala, so the day is [2026-03-09T23:00Z, 2026-03-10T23:00Z)
        verify(transactions).sumSentBetween(10L, TransactionType.TRANSFER, TransactionStatus.COMPLETED,
                Instant.parse("2026-03-09T23:00:00Z"), Instant.parse("2026-03-10T23:00:00Z"));
    }

    @Test
    void transferReplayReturnsStoredWithoutMovingMoney() {
        WalletTransaction stored = TestData.withId(new WalletTransaction(TransactionType.TRANSFER, 3_000, "XAF",
                aliceAcc, bobAcc, "rent", "t1", WalletService.fingerprint(TransactionType.TRANSFER, 10L, 20L,
                3_000, "XAF", "rent"), alice.getId(), null, NOW), 88L);
        when(transactions.findByUserIdAndIdempotencyKey(alice.getId(), "t1")).thenReturn(Optional.of(stored));

        OperationResult r = service.transfer(alice, "t1", transferReq(3_000));

        assertThat(r.replayed()).isTrue();
        assertThat(r.transaction().id()).isEqualTo(88L);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
        assertThat(bobAcc.getBalance()).isEqualTo(500);
        assertThat(savedEntries).isEmpty();
    }

    @Test
    void transferKeyReusedWithDifferentDestinationConflicts() {
        WalletTransaction stored = new WalletTransaction(TransactionType.TRANSFER, 3_000, "XAF", aliceAcc, bobAcc,
                "rent", "t1", WalletService.fingerprint(TransactionType.TRANSFER, 10L, 20L, 3_000, "XAF", "rent"),
                alice.getId(), null, NOW);
        when(transactions.findByUserIdAndIdempotencyKey(alice.getId(), "t1")).thenReturn(Optional.of(stored));
        assertThatThrownBy(() -> service.transfer(alice, "t1", new TransferRequest(10L, 30L, 3_000, "XAF", "rent")))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void sameKeyForDifferentUsersIsLookedUpPerUser() {
        service.transfer(alice, "shared", transferReq(1_000));
        verify(transactions).findByUserIdAndIdempotencyKey(alice.getId(), "shared");
        verify(transactions, never()).findByUserIdAndIdempotencyKey(eq(bob.getId()), any());
    }

    @Test
    void keyIsTrimmedBeforeLookup() {
        service.transfer(alice, "  t-trim  ", transferReq(1_000));
        verify(transactions).findByUserIdAndIdempotencyKey(alice.getId(), "t-trim");
    }

    @Test
    void fingerprintIsStableAndSensitiveToEveryField() {
        String base = WalletService.fingerprint(TransactionType.TRANSFER, 1L, 2L, 100, "XAF", "d");
        assertThat(base).hasSize(64).isEqualTo(WalletService.fingerprint(TransactionType.TRANSFER, 1L, 2L, 100, "XAF", "d"));
        assertThat(base).isNotEqualTo(WalletService.fingerprint(TransactionType.DEPOSIT, 1L, 2L, 100, "XAF", "d"));
        assertThat(base).isNotEqualTo(WalletService.fingerprint(TransactionType.TRANSFER, 3L, 2L, 100, "XAF", "d"));
        assertThat(base).isNotEqualTo(WalletService.fingerprint(TransactionType.TRANSFER, 1L, 3L, 100, "XAF", "d"));
        assertThat(base).isNotEqualTo(WalletService.fingerprint(TransactionType.TRANSFER, 1L, 2L, 101, "XAF", "d"));
        assertThat(base).isNotEqualTo(WalletService.fingerprint(TransactionType.TRANSFER, 1L, 2L, 100, "EUR", "d"));
        assertThat(base).isNotEqualTo(WalletService.fingerprint(TransactionType.TRANSFER, 1L, 2L, 100, "XAF", "e"));
    }

    @Test
    void sequenceOfOperationsKeepsLedgerConsistentWithBalances() {
        service.deposit(admin, "d1", new DepositRequest(10L, 5_000, "XAF", null));
        service.withdraw(alice, "w1", new WithdrawRequest(10L, 2_000, "XAF", null));
        service.transfer(alice, "t1", transferReq(4_000));
        service.transfer(bob, "t2", new TransferRequest(20L, 10L, 1_000, "XAF", null));

        long aliceNet = savedEntries.stream().filter(e -> e.getAccount() == aliceAcc)
                .mapToLong(e -> e.getDirection() == EntryDirection.CREDIT ? e.getAmount() : -e.getAmount()).sum();
        long bobNet = savedEntries.stream().filter(e -> e.getAccount() == bobAcc)
                .mapToLong(e -> e.getDirection() == EntryDirection.CREDIT ? e.getAmount() : -e.getAmount()).sum();
        // opening balances were credited without ledger entries (10_000 and 500)
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000 + aliceNet);
        assertThat(bobAcc.getBalance()).isEqualTo(500 + bobNet);
        assertThat(aliceAcc.getBalance()).isGreaterThanOrEqualTo(0);
        assertThat(bobAcc.getBalance()).isGreaterThanOrEqualTo(0);
    }

    // ---------------- reverse ----------------

    private WalletTransaction completedTransfer(long id, long amount) {
        return TestData.withId(new WalletTransaction(TransactionType.TRANSFER, amount, "XAF", aliceAcc, bobAcc,
                "rent", "t-orig", "h", alice.getId(), null, NOW), id);
    }

    @Test
    void reverseMovesMoneyBackAndMarksOriginalReversed() {
        // simulate that the original transfer of 300 already happened
        aliceAcc.debit(300);
        bobAcc.credit(300);
        WalletTransaction original = completedTransfer(5, 300);
        when(transactions.findByIdForUpdate(5L)).thenReturn(Optional.of(original));

        OperationResult r = service.reverse(admin, 5L, "mistake");

        assertThat(r.replayed()).isFalse();
        assertThat(r.transaction().type()).isEqualTo(TransactionType.REVERSAL);
        assertThat(r.transaction().reversalOfId()).isEqualTo(5L);
        assertThat(r.transaction().sourceAccountId()).isEqualTo(20L);
        assertThat(r.transaction().destinationAccountId()).isEqualTo(10L);
        assertThat(r.transaction().description()).isEqualTo("Reversal of transaction 5: mistake");
        assertThat(original.getStatus()).isEqualTo(TransactionStatus.REVERSED);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
        assertThat(bobAcc.getBalance()).isEqualTo(500);
        assertThat(savedEntries).hasSize(2);
        assertThat(signedSum(savedEntries)).isZero();
        verify(transactions).save(original);
    }

    @Test
    void reverseWithoutReasonHasPlainDescription() {
        aliceAcc.debit(300);
        bobAcc.credit(300);
        when(transactions.findByIdForUpdate(5L)).thenReturn(Optional.of(completedTransfer(5, 300)));
        OperationResult r = service.reverse(admin, 5L, null);
        assertThat(r.transaction().description()).isEqualTo("Reversal of transaction 5");
    }

    @Test
    void reverseTruncatesLongDescriptionTo200() {
        aliceAcc.debit(300);
        bobAcc.credit(300);
        when(transactions.findByIdForUpdate(5L)).thenReturn(Optional.of(completedTransfer(5, 300)));
        OperationResult r = service.reverse(admin, 5L, "r".repeat(200));
        assertThat(r.transaction().description()).hasSize(200);
    }

    @Test
    void reverseByNonAdminIsForbidden() {
        assertThatThrownBy(() -> service.reverse(alice, 5L, null)).isInstanceOf(ForbiddenException.class);
        verify(transactions, never()).findByIdForUpdate(anyLong());
    }

    @Test
    void reverseUnknownTransactionIs404() {
        when(transactions.findByIdForUpdate(404L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.reverse(admin, 404L, null)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void reverseOfDepositIsRejected() {
        WalletTransaction dep = TestData.withId(new WalletTransaction(TransactionType.DEPOSIT, 100, "XAF", null,
                aliceAcc, null, "k", "h", admin.getId(), null, NOW), 6);
        when(transactions.findByIdForUpdate(6L)).thenReturn(Optional.of(dep));
        assertThatThrownBy(() -> service.reverse(admin, 6L, null))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("only transfers");
    }

    @Test
    void doubleReversalByAnotherAdminIsConflict() {
        WalletTransaction original = completedTransfer(5, 300);
        original.markReversed();
        when(transactions.findByIdForUpdate(5L)).thenReturn(Optional.of(original));

        assertThatThrownBy(() -> service.reverse(admin, 5L, null))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already reversed");
        assertThat(savedEntries).isEmpty();
    }

    @Test
    void doubleReversalBySameAdminReplaysTheFirstReversal() {
        WalletTransaction first = TestData.withId(new WalletTransaction(TransactionType.REVERSAL, 300, "XAF",
                bobAcc, aliceAcc, "Reversal of transaction 5", "reversal:5",
                WalletService.fingerprint(TransactionType.REVERSAL, 5L, null, 0, "-", ""),
                admin.getId(), 5L, NOW), 200L);
        when(transactions.findByUserIdAndIdempotencyKey(admin.getId(), "reversal:5")).thenReturn(Optional.of(first));

        OperationResult r = service.reverse(admin, 5L, null);

        assertThat(r.replayed()).isTrue();
        assertThat(r.transaction().id()).isEqualTo(200L);
        assertThat(savedEntries).isEmpty();
        verify(transactions, never()).findByIdForUpdate(anyLong());
    }

    @Test
    void reverseFailsWhenReceiverNoLongerHoldsTheAmount() {
        aliceAcc.debit(300);
        bobAcc.credit(300);
        bobAcc.debit(700); // receiver spent money: only 100 left
        WalletTransaction original = completedTransfer(5, 300);
        when(transactions.findByIdForUpdate(5L)).thenReturn(Optional.of(original));

        assertThatThrownBy(() -> service.reverse(admin, 5L, null)).isInstanceOf(InsufficientFundsException.class);
        assertThat(original.getStatus()).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(bobAcc.getBalance()).isEqualTo(100);
        assertThat(savedEntries).isEmpty();
    }

    @Test
    void reverseFailsWhenAnAccountIsClosed() {
        Account closedDest = TestData.account(21, bob, "XAF", 0);
        closedDest.close();
        register(closedDest);
        WalletTransaction original = TestData.withId(new WalletTransaction(TransactionType.TRANSFER, 300, "XAF",
                aliceAcc, closedDest, null, "k", "h", alice.getId(), null, NOW), 7);
        when(transactions.findByIdForUpdate(7L)).thenReturn(Optional.of(original));
        assertThatThrownBy(() -> service.reverse(admin, 7L, null))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("closed");
    }

    @Test
    void reverseAllowsFrozenAccounts() {
        aliceAcc.debit(300);
        bobAcc.credit(300);
        bobAcc.freeze();
        when(transactions.findByIdForUpdate(5L)).thenReturn(Optional.of(completedTransfer(5, 300)));
        OperationResult r = service.reverse(admin, 5L, null);
        assertThat(r.transaction().type()).isEqualTo(TransactionType.REVERSAL);
        assertThat(aliceAcc.getBalance()).isEqualTo(10_000);
    }

    @Test
    void reverseLocksAccountsInAscendingOrder() {
        aliceAcc.debit(300);
        bobAcc.credit(300);
        when(transactions.findByIdForUpdate(5L)).thenReturn(Optional.of(completedTransfer(5, 300)));
        service.reverse(admin, 5L, null);
        InOrder order = inOrder(accounts);
        order.verify(accounts).findByIdForUpdate(10L);
        order.verify(accounts).findByIdForUpdate(20L);
    }

    // ---------------- get / history ----------------

    @Test
    void getReturnsTransactionToParticipant() {
        WalletTransaction tx = completedTransfer(5, 300);
        when(transactions.findById(5L)).thenReturn(Optional.of(tx));
        TransactionResponse r = service.get(5L, bob);
        assertThat(r.id()).isEqualTo(5L);
        assertThat(service.get(5L, alice).id()).isEqualTo(5L);
    }

    @Test
    void getReturnsTransactionToAdmin() {
        when(transactions.findById(5L)).thenReturn(Optional.of(completedTransfer(5, 300)));
        assertThat(service.get(5L, admin).id()).isEqualTo(5L);
    }

    @Test
    void getHidesTransactionFromStrangersAs404() {
        User eve = TestData.user(9, "eve@x.com", Role.USER);
        when(transactions.findById(5L)).thenReturn(Optional.of(completedTransfer(5, 300)));
        assertThatThrownBy(() -> service.get(5L, eve)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getUnknownIs404() {
        when(transactions.findById(1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(1L, admin)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getDepositVisibleToDestinationOwnerOnly() {
        WalletTransaction dep = TestData.withId(new WalletTransaction(TransactionType.DEPOSIT, 100, "XAF", null,
                aliceAcc, null, "k", "h", admin.getId(), null, NOW), 6);
        when(transactions.findById(6L)).thenReturn(Optional.of(dep));
        assertThat(service.get(6L, alice).id()).isEqualTo(6L);
        assertThatThrownBy(() -> service.get(6L, bob)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void historyMapsPageAndDefaultsFilters() {
        Pageable pageable = PageRequest.of(0, 10);
        when(transactions.search(eq(2L), eq("ALL"), any(), any(), any(), any(), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(completedTransfer(5, 300)), pageable, 1));

        PageResponse<TransactionResponse> page = service.history(alice, null, null, null, null, null, pageable);

        assertThat(page.content()).hasSize(1);
        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(10);
    }

    @Test
    void historyNormalizesDirectionToUpperCase() {
        Pageable pageable = PageRequest.of(0, 10);
        when(transactions.search(eq(2L), eq("IN"), any(), any(), any(), any(), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));
        assertThat(service.history(alice, null, null, " in ", null, null, pageable).content()).isEmpty();
        verify(transactions).search(eq(2L), eq("IN"), any(), any(), any(), any(), eq(pageable));
    }

    @Test
    void historyRejectsUnknownDirection() {
        assertThatThrownBy(() -> service.history(alice, null, null, "SIDEWAYS", null, null, PageRequest.of(0, 10)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void historyRejectsReversedDateRange() {
        assertThatThrownBy(() -> service.history(alice, null, null, null, LocalDate.of(2026, 3, 10),
                LocalDate.of(2026, 3, 1), PageRequest.of(0, 10)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void historyPassesTypeAndStatusFilters() {
        Pageable pageable = PageRequest.of(0, 10);
        when(transactions.search(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));
        service.history(alice, TransactionType.TRANSFER, TransactionStatus.REVERSED, "OUT", null, null, pageable);
        verify(transactions).search(eq(2L), eq("OUT"), eq(List.of(TransactionType.TRANSFER)),
                eq(List.of(TransactionStatus.REVERSED)), any(), any(), eq(pageable));
    }
}
