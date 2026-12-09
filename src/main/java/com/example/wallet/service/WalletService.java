package com.example.wallet.service;

import com.example.wallet.config.WalletProperties;
import com.example.wallet.domain.Account;
import com.example.wallet.domain.AccountStatus;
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
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Every money movement lives here. Rules shared by all operations:
 * <ul>
 *   <li>amounts are positive long minor units, within [minAmount, maxAmount];</li>
 *   <li>the Idempotency-Key is required, scoped to the calling user; the same key with the same
 *       payload returns the stored transaction (replayed = true), with another payload it is
 *       rejected with 422;</li>
 *   <li>accounts are locked with SELECT ... FOR UPDATE in ascending id order (no deadlocks);</li>
 *   <li>each balance change writes a LedgerEntry with the balance after it.</li>
 * </ul>
 * Deposit and withdrawal move money across the edge of the system (the other side is outside
 * cash), so they write one entry; transfers and reversals write one DEBIT and one CREDIT.
 */
@Service
public class WalletService {

    private static final Pattern KEY_PATTERN = Pattern.compile("[A-Za-z0-9._:\\-]{1,100}");

    private final AccountRepository accounts;
    private final WalletTransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final WalletProperties props;
    private final BusinessCalendar calendar;

    public WalletService(AccountRepository accounts,
                         WalletTransactionRepository transactions,
                         LedgerEntryRepository entries,
                         WalletProperties props,
                         BusinessCalendar calendar) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.entries = entries;
        this.props = props;
        this.calendar = calendar;
    }

    /** Simulated cash-in. ADMIN only: it creates money out of nothing, so it funds test wallets. */
    @Transactional
    public OperationResult deposit(User caller, String idempotencyKey, DepositRequest req) {
        if (caller.getRole() != Role.ADMIN) {
            throw new ForbiddenException("only an administrator can deposit funds");
        }
        String key = checkKey(idempotencyKey);
        String currency = currencyCode(req.currency());
        String description = cleanDescription(req.description());
        String hash = fingerprint(TransactionType.DEPOSIT, null, req.accountId(), req.amount(), currency, description);

        Optional<OperationResult> replay = replay(caller, key, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        checkAmount(req.amount());

        Account account = lockAll(req.accountId()).get(req.accountId());
        requireActive(account, "account");
        requireCurrency(account, currency);

        account.credit(req.amount());
        Instant now = calendar.now();
        WalletTransaction tx = transactions.saveAndFlush(new WalletTransaction(
                TransactionType.DEPOSIT, req.amount(), currency, null, account,
                description, key, hash, caller.getId(), null, now));
        entries.save(new LedgerEntry(tx, account, EntryDirection.CREDIT, req.amount(), account.getBalance(), now));
        return new OperationResult(TransactionResponse.of(tx), false);
    }

    /** Simulated cash-out. Only the owner, only from an ACTIVE account, only within the balance. */
    @Transactional
    public OperationResult withdraw(User caller, String idempotencyKey, WithdrawRequest req) {
        String key = checkKey(idempotencyKey);
        String currency = currencyCode(req.currency());
        String description = cleanDescription(req.description());
        String hash = fingerprint(TransactionType.WITHDRAWAL, req.accountId(), null, req.amount(), currency, description);

        Optional<OperationResult> replay = replay(caller, key, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        checkAmount(req.amount());

        Account account = lockAll(req.accountId()).get(req.accountId());
        requireOwner(account, caller);
        requireActive(account, "account");
        requireCurrency(account, currency);

        account.debit(req.amount());
        Instant now = calendar.now();
        WalletTransaction tx = transactions.saveAndFlush(new WalletTransaction(
                TransactionType.WITHDRAWAL, req.amount(), currency, account, null,
                description, key, hash, caller.getId(), null, now));
        entries.save(new LedgerEntry(tx, account, EntryDirection.DEBIT, req.amount(), account.getBalance(), now));
        return new OperationResult(TransactionResponse.of(tx), false);
    }

    /** Moves money between two accounts of the same currency. The caller must own the source. */
    @Transactional
    public OperationResult transfer(User caller, String idempotencyKey, TransferRequest req) {
        String key = checkKey(idempotencyKey);
        String currency = currencyCode(req.currency());
        String description = cleanDescription(req.description());
        String hash = fingerprint(TransactionType.TRANSFER, req.sourceAccountId(), req.destinationAccountId(),
                req.amount(), currency, description);

        Optional<OperationResult> replay = replay(caller, key, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        if (req.sourceAccountId().equals(req.destinationAccountId())) {
            throw new BadRequestException("source and destination accounts must be different");
        }
        checkAmount(req.amount());

        Map<Long, Account> locked = lockAll(req.sourceAccountId(), req.destinationAccountId());
        Account source = locked.get(req.sourceAccountId());
        Account destination = locked.get(req.destinationAccountId());

        requireOwner(source, caller);
        requireCurrency(source, currency);
        if (!destination.getCurrency().equals(currency)) {
            throw new BadRequestException("cross-currency transfers are not supported: destination account is in "
                    + destination.getCurrency());
        }
        requireActive(source, "source account");
        requireActive(destination, "destination account");
        if (source.getBalance() < req.amount()) {
            throw new InsufficientFundsException("insufficient funds");
        }
        enforceDailyLimit(source, req.amount());

        source.debit(req.amount());
        destination.credit(req.amount());
        Instant now = calendar.now();
        WalletTransaction tx = transactions.saveAndFlush(new WalletTransaction(
                TransactionType.TRANSFER, req.amount(), currency, source, destination,
                description, key, hash, caller.getId(), null, now));
        entries.save(new LedgerEntry(tx, source, EntryDirection.DEBIT, req.amount(), source.getBalance(), now));
        entries.save(new LedgerEntry(tx, destination, EntryDirection.CREDIT, req.amount(), destination.getBalance(), now));
        return new OperationResult(TransactionResponse.of(tx), false);
    }

    /**
     * ADMIN reverses a COMPLETED transfer, once. The money goes back from the receiver to the
     * sender through a new REVERSAL transaction with opposing entries; the original becomes
     * REVERSED. The receiver must still hold the amount. Accounts may be FROZEN but not CLOSED.
     */
    @Transactional
    public OperationResult reverse(User caller, Long transactionId, String reason) {
        if (caller.getRole() != Role.ADMIN) {
            throw new ForbiddenException("only an administrator can reverse a transaction");
        }
        String key = "reversal:" + transactionId;
        String cleanReason = cleanDescription(reason);
        String hash = fingerprint(TransactionType.REVERSAL, transactionId, null, 0, "-", "");

        Optional<OperationResult> replay = replay(caller, key, hash);
        if (replay.isPresent()) {
            return replay.get();
        }

        WalletTransaction original = transactions.findByIdForUpdate(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
        if (original.getType() != TransactionType.TRANSFER) {
            throw new BusinessRuleException("only transfers can be reversed");
        }
        if (original.getStatus() == TransactionStatus.REVERSED) {
            throw new ConflictException("transaction was already reversed");
        }
        if (original.getStatus() != TransactionStatus.COMPLETED) {
            throw new BusinessRuleException("only COMPLETED transfers can be reversed");
        }

        Long sourceId = original.getSourceAccount().getId();
        Long destinationId = original.getDestinationAccount().getId();
        Map<Long, Account> locked = lockAll(sourceId, destinationId);
        Account originalSource = locked.get(sourceId);
        Account originalDestination = locked.get(destinationId);

        if (originalSource.getStatus() == AccountStatus.CLOSED
                || originalDestination.getStatus() == AccountStatus.CLOSED) {
            throw new BusinessRuleException("cannot reverse: an account is closed");
        }
        long amount = original.getAmount();
        if (originalDestination.getBalance() < amount) {
            throw new InsufficientFundsException("cannot reverse: the receiver no longer holds the amount");
        }

        originalDestination.debit(amount);
        originalSource.credit(amount);
        Instant now = calendar.now();
        String description = "Reversal of transaction " + transactionId
                + (cleanReason == null ? "" : ": " + cleanReason);
        if (description.length() > 200) {
            description = description.substring(0, 200);
        }
        WalletTransaction reversal = transactions.saveAndFlush(new WalletTransaction(
                TransactionType.REVERSAL, amount, original.getCurrency(), originalDestination, originalSource,
                description, key, hash, caller.getId(), original.getId(), now));
        entries.save(new LedgerEntry(reversal, originalDestination, EntryDirection.DEBIT, amount,
                originalDestination.getBalance(), now));
        entries.save(new LedgerEntry(reversal, originalSource, EntryDirection.CREDIT, amount,
                originalSource.getBalance(), now));
        original.markReversed();
        transactions.save(original);
        return new OperationResult(TransactionResponse.of(reversal), false);
    }

    /** One transaction: visible to the owners of its accounts and to ADMIN, otherwise 404. */
    @Transactional(readOnly = true)
    public TransactionResponse get(Long id, User caller) {
        WalletTransaction tx = transactions.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
        if (caller.getRole() != Role.ADMIN && !isParticipant(tx, caller.getId())) {
            throw new ResourceNotFoundException("Transaction not found");
        }
        return TransactionResponse.of(tx);
    }

    /**
     * The caller's history. direction: ALL, IN or OUT (seen from the caller's accounts).
     * from/to are inclusive dates in the business time zone; every filter is optional.
     */
    @Transactional(readOnly = true)
    public PageResponse<TransactionResponse> history(User caller,
                                                     TransactionType type,
                                                     TransactionStatus status,
                                                     String direction,
                                                     LocalDate from,
                                                     LocalDate to,
                                                     Pageable pageable) {
        String dir = direction == null || direction.isBlank() ? "ALL" : direction.trim().toUpperCase(Locale.ROOT);
        if (!List.of("ALL", "IN", "OUT").contains(dir)) {
            throw new BadRequestException("direction must be ALL, IN or OUT");
        }
        calendar.requireOrdered(from, to);
        List<TransactionType> types = type == null ? List.of(TransactionType.values()) : List.of(type);
        List<TransactionStatus> statuses = status == null ? List.of(TransactionStatus.values()) : List.of(status);
        return PageResponse.of(transactions.search(caller.getId(), dir, types, statuses,
                        calendar.fromBound(from), calendar.toBoundExclusive(to), pageable)
                .map(TransactionResponse::of));
    }

    // ---- helpers -------------------------------------------------------------------------

    /** Locks the accounts FOR UPDATE in ascending id order and returns them by id. */
    private Map<Long, Account> lockAll(Long... ids) {
        TreeSet<Long> sorted = new TreeSet<>(List.of(ids));
        Map<Long, Account> locked = new LinkedHashMap<>();
        for (Long id : sorted) {
            Account account = accounts.findByIdForUpdate(id)
                    .orElseThrow(() -> new ResourceNotFoundException("Account " + id + " not found"));
            locked.put(id, account);
        }
        return locked;
    }

    private Optional<OperationResult> replay(User caller, String key, String hash) {
        return transactions.findByUserIdAndIdempotencyKey(caller.getId(), key).map(existing -> {
            if (!existing.getRequestHash().equals(hash)) {
                throw new IdempotencyConflictException();
            }
            return new OperationResult(TransactionResponse.of(existing), true);
        });
    }

    private void enforceDailyLimit(Account source, long amount) {
        LocalDate today = calendar.today();
        long sentToday = transactions.sumSentBetween(source.getId(), TransactionType.TRANSFER,
                TransactionStatus.COMPLETED, calendar.startOfDay(today), calendar.endOfDayExclusive(today));
        if (sentToday + amount > props.dailyTransferLimit()) {
            throw new BusinessRuleException("daily transfer limit exceeded (limit " + props.dailyTransferLimit()
                    + ", already sent today " + sentToday + ", minor units)");
        }
    }

    private void checkAmount(long amount) {
        if (amount <= 0) {
            throw new BadRequestException("amount must be greater than 0");
        }
        if (amount < props.minAmount()) {
            throw new BusinessRuleException("amount is below the minimum of " + props.minAmount() + " (minor units)");
        }
        if (amount > props.maxAmount()) {
            throw new BusinessRuleException("amount is above the maximum of " + props.maxAmount() + " (minor units)");
        }
    }

    private static void requireOwner(Account account, User caller) {
        if (!account.getOwner().getId().equals(caller.getId())) {
            throw new ForbiddenException("you do not own this account");
        }
    }

    private static void requireActive(Account account, String label) {
        if (!account.isActive()) {
            throw new BusinessRuleException(label + " is " + account.getStatus() + ", not ACTIVE");
        }
    }

    private static void requireCurrency(Account account, String currency) {
        if (!account.getCurrency().equals(currency)) {
            throw new BadRequestException("currency " + currency + " does not match the account currency "
                    + account.getCurrency());
        }
    }

    private static boolean isParticipant(WalletTransaction tx, Long userId) {
        return (tx.getSourceAccount() != null && tx.getSourceAccount().getOwner().getId().equals(userId))
                || (tx.getDestinationAccount() != null && tx.getDestinationAccount().getOwner().getId().equals(userId));
    }

    private static String checkKey(String key) {
        if (key == null || key.isBlank()) {
            throw new BadRequestException("Idempotency-Key header is required");
        }
        String k = key.trim();
        if (!KEY_PATTERN.matcher(k).matches()) {
            throw new BadRequestException(
                    "Idempotency-Key must be 1-100 characters: letters, digits, '.', '_', ':' or '-'");
        }
        return k;
    }

    private static String currencyCode(String currency) {
        return currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
    }

    private static String cleanDescription(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        return description.trim();
    }

    /** SHA-256 over the payload fields: two requests are "the same" only if all of them match. */
    static String fingerprint(TransactionType type, Long source, Long destination,
                              long amount, String currency, String description) {
        String canonical = type + "|" + source + "|" + destination + "|" + amount + "|" + currency
                + "|" + (description == null ? "" : description);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
