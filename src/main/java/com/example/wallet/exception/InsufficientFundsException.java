package com.example.wallet.exception;

/** 422, the account balance cannot cover the amount. */
public class InsufficientFundsException extends BusinessRuleException {

    public InsufficientFundsException(String message) {
        super(message);
    }
}
