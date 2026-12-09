package com.example.wallet.service;

import com.example.wallet.domain.Account;
import com.example.wallet.domain.EntryDirection;
import com.example.wallet.domain.LedgerEntry;
import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import com.example.wallet.dto.PageResponse;
import com.example.wallet.dto.StatementDtos.EntryResponse;
import com.example.wallet.dto.StatementDtos.StatementResponse;
import com.example.wallet.exception.BadRequestException;
import com.example.wallet.exception.ResourceNotFoundException;
import com.example.wallet.repository.AccountRepository;
import com.example.wallet.repository.LedgerEntryRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Account statement computed only from ledger entries: the opening balance is the balance_after of
 * the last entry before the range (0 if none), the totals are sums of entries in the range.
 */
@Service
public class StatementService {

    private final AccountRepository accounts;
    private final LedgerEntryRepository entries;
    private final BusinessCalendar calendar;

    public StatementService(AccountRepository accounts,
                            LedgerEntryRepository entries,
                            BusinessCalendar calendar) {
        this.accounts = accounts;
        this.entries = entries;
        this.calendar = calendar;
    }

    @Transactional(readOnly = true)
    public StatementResponse statement(User caller, Long accountId, LocalDate from, LocalDate to, Pageable pageable) {
        if (from == null || to == null) {
            throw new BadRequestException("from and to are required (yyyy-MM-dd)");
        }
        calendar.requireOrdered(from, to);
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        if (caller.getRole() != Role.ADMIN && !account.getOwner().getId().equals(caller.getId())) {
            throw new ResourceNotFoundException("Account not found");
        }

        Instant start = calendar.startOfDay(from);
        Instant end = calendar.endOfDayExclusive(to);

        long opening = entries.findFirstByAccountIdAndCreatedAtLessThanOrderByIdDesc(accountId, start)
                .map(LedgerEntry::getBalanceAfter)
                .orElse(0L);
        long credits = entries.sumBetween(accountId, EntryDirection.CREDIT, start, end);
        long debits = entries.sumBetween(accountId, EntryDirection.DEBIT, start, end);
        PageResponse<EntryResponse> page = PageResponse.of(
                entries.findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(accountId, start, end, pageable)
                        .map(EntryResponse::of));

        return new StatementResponse(accountId, account.getCurrency(), from, to,
                opening, credits, debits, opening + credits - debits, page);
    }
}
