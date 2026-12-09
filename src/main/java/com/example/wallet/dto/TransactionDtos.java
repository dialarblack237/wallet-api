package com.example.wallet.dto;

import com.example.wallet.domain.TransactionStatus;
import com.example.wallet.domain.TransactionType;
import com.example.wallet.domain.WalletTransaction;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/** All amounts are long minor units plus a currency code. */
public final class TransactionDtos {

    private TransactionDtos() {}

    public record DepositRequest(
            @NotNull(message = "accountId is required") Long accountId,
            @Positive(message = "amount must be greater than 0") long amount,
            @NotBlank(message = "currency is required")
            @Size(min = 3, max = 3, message = "currency must be a 3-letter code") String currency,
            @Size(max = 200, message = "description must be at most 200 characters") String description
    ) {}

    public record WithdrawRequest(
            @NotNull(message = "accountId is required") Long accountId,
            @Positive(message = "amount must be greater than 0") long amount,
            @NotBlank(message = "currency is required")
            @Size(min = 3, max = 3, message = "currency must be a 3-letter code") String currency,
            @Size(max = 200, message = "description must be at most 200 characters") String description
    ) {}

    public record TransferRequest(
            @NotNull(message = "sourceAccountId is required") Long sourceAccountId,
            @NotNull(message = "destinationAccountId is required") Long destinationAccountId,
            @Positive(message = "amount must be greater than 0") long amount,
            @NotBlank(message = "currency is required")
            @Size(min = 3, max = 3, message = "currency must be a 3-letter code") String currency,
            @Size(max = 200, message = "description must be at most 200 characters") String description
    ) {}

    public record ReverseRequest(
            @Size(max = 200, message = "reason must be at most 200 characters") String reason
    ) {}

    public record TransactionResponse(
            Long id,
            TransactionType type,
            TransactionStatus status,
            long amount,
            String currency,
            Long sourceAccountId,
            Long destinationAccountId,
            String description,
            Long reversalOfId,
            Instant createdAt
    ) {
        public static TransactionResponse of(WalletTransaction t) {
            return new TransactionResponse(
                    t.getId(), t.getType(), t.getStatus(), t.getAmount(), t.getCurrency(),
                    t.getSourceAccount() == null ? null : t.getSourceAccount().getId(),
                    t.getDestinationAccount() == null ? null : t.getDestinationAccount().getId(),
                    t.getDescription(), t.getReversalOfId(), t.getCreatedAt());
        }
    }

    /** replayed is true when the Idempotency-Key matched an earlier request (HTTP 200 instead of 201). */
    public record OperationResult(TransactionResponse transaction, boolean replayed) {}
}
