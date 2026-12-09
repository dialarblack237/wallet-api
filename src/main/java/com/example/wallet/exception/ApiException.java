package com.example.wallet.exception;

import org.springframework.http.HttpStatus;

/** Base class for every expected business error. Each subclass carries its HTTP status. */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;

    protected ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
