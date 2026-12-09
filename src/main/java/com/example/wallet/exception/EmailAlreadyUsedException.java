package com.example.wallet.exception;

/** 409, the email is already registered. */
public class EmailAlreadyUsedException extends ConflictException {

    public EmailAlreadyUsedException(String message) {
        super(message);
    }
}
