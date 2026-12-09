package com.example.wallet.exception;

import org.springframework.http.HttpStatus;

/** 422, the Idempotency-Key was already used with a different payload. */
public class IdempotencyConflictException extends ApiException {

    public IdempotencyConflictException() {
        super(HttpStatus.UNPROCESSABLE_ENTITY,
                "Idempotency-Key was already used with a different request");
    }
}
