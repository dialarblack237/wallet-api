package com.example.wallet.exception;

import org.springframework.http.HttpStatus;

/** 409, the request conflicts with the current state. */
public class ConflictException extends ApiException {

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
