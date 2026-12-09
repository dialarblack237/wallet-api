package com.example.wallet.domain;

/** DEPOSIT and WITHDRAWAL touch one account (the other side is outside cash); TRANSFER and REVERSAL touch two. */
public enum TransactionType {
    DEPOSIT,
    WITHDRAWAL,
    TRANSFER,
    REVERSAL
}
