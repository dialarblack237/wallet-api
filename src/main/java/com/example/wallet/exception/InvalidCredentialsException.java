package com.example.wallet.exception;

import org.springframework.http.HttpStatus;

/** 401, wrong email or password. The message never says which of the two was wrong. */
public class InvalidCredentialsException extends ApiException {

    public InvalidCredentialsException() {
        super(HttpStatus.UNAUTHORIZED, "invalid email or password");
    }
}
