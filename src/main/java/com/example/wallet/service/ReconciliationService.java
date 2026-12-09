package com.example.wallet.service;

import com.example.wallet.domain.Account;
import com.example.wallet.dto.StatementDtos.Mismatch;
import com.example.wallet.dto.StatementDtos.ReconciliationReport;
import com.example.wallet.repository.AccountRepository;
import com.example.wallet.repository.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Integrity check: for every account, sum(CREDIT) - sum(DEBIT) over its ledger entries must equal
 * its stored balance. An account with no entries must have balance 0.
 */
@Service
public class ReconciliationService {

    private final AccountRepository accounts;
    private final LedgerEntryRepository entries;
    private final BusinessCalendar calendar;

    public ReconciliationService(AccountRepository accounts,
                                 LedgerEntryRepository entries,
                                 BusinessCalendar calendar) {
        this.accounts = accounts;
        this.entries = entries;
        this.calendar = calendar;
    }

    @Transactional(readOnly = true)
    public ReconciliationReport check() {
        Map<Long, Long> net = new HashMap<>();
        for (Object[] row : entries.netByAccount()) {
            net.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }
        List<Account> all = accounts.findAll();
        List<Mismatch> mismatches = new ArrayList<>();
        for (Account account : all) {
            long ledgerSum = net.getOrDefault(account.getId(), 0L);
            if (ledgerSum != account.getBalance()) {
                mismatches.add(new Mismatch(account.getId(), account.getCurrency(),
                        account.getBalance(), ledgerSum, account.getBalance() - ledgerSum));
            }
        }
        return new ReconciliationReport(mismatches.isEmpty(), all.size(), calendar.now(), mismatches);
    }
}
