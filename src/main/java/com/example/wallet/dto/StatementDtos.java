package com.example.wallet.dto;

import com.example.wallet.domain.EntryDirection;
import com.example.wallet.domain.LedgerEntry;

import java.time.Instant;
import java.time.LocalDate;

public final class StatementDtos {

    private StatementDtos() {}

    public record EntryResponse(
            Long id,
            Long transactionId,
            EntryDirection direction,
            long amount,
            long balanceAfter,
            Instant createdAt
    ) {
        public static EntryResponse of(LedgerEntry e) {
            return new EntryResponse(e.getId(), e.getTransaction().getId(), e.getDirection(),
                    e.getAmount(), e.getBalanceAfter(), e.getCreatedAt());
        }
    }

    /**
     * Statement for [from, to] (both dates inclusive, business time zone).
     * closingBalance = openingBalance + totalCredits - totalDebits.
     */
    public record StatementResponse(
            Long accountId,
            String currency,
            LocalDate from,
            LocalDate to,
            long openingBalance,
            long totalCredits,
            long totalDebits,
            long closingBalance,
            PageResponse<EntryResponse> entries
    ) {}

    public record Mismatch(Long accountId, String currency, long balance, long ledgerSum, long difference) {}

    public record ReconciliationReport(
            boolean consistent,
            int accountsChecked,
            Instant checkedAt,
            java.util.List<Mismatch> mismatches
    ) {}
}
