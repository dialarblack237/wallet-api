package com.example.wallet.dto;

import com.example.wallet.domain.Account;
import com.example.wallet.domain.AccountStatus;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class AccountDtos {

    private AccountDtos() {}

    /** currency is optional: the configured default (XAF) is used when it is missing. */
    public record CreateAccountRequest(
            @Size(min = 3, max = 3, message = "currency must be a 3-letter code")
            String currency
    ) {}

    /** balance is in minor units (long), never a decimal. */
    public record AccountResponse(
            Long id,
            Long ownerId,
            String currency,
            long balance,
            AccountStatus status,
            Instant createdAt
    ) {
        public static AccountResponse of(Account a) {
            return new AccountResponse(a.getId(), a.getOwner().getId(), a.getCurrency(),
                    a.getBalance(), a.getStatus(), a.getCreatedAt());
        }
    }
}
