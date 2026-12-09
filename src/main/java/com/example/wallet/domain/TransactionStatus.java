package com.example.wallet.domain;

/**
 * Operations are synchronous, so today a stored transaction is COMPLETED, or REVERSED once an admin
 * reversed it. PENDING and FAILED are reserved for asynchronous providers: a failed operation is
 * rolled back and leaves no row.
 */
public enum TransactionStatus {
    PENDING,
    COMPLETED,
    FAILED,
    REVERSED
}
