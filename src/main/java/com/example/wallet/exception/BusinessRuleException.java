package com.example.wallet.exception;

import org.springframework.http.HttpStatus;

/** 422, the request is well formed but a business rule forbids it (funds, limits, account state). */
public class BusinessRuleException extends ApiException {

    public BusinessRuleException(String message) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
