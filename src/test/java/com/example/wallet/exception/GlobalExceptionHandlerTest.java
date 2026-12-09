package com.example.wallet.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.wallet.dto.ApiError;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/x");

    @SuppressWarnings("unused")
    void target(String body) {}

    @Test
    void apiExceptionKeepsItsStatusAndMessage() {
        ResponseEntity<ApiError> r = handler.handleApi(new ResourceNotFoundException("no account"), req);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(r.getBody().message()).isEqualTo("no account");
        assertThat(r.getBody().status()).isEqualTo(404);
        assertThat(r.getBody().error()).isEqualTo("Not Found");
        assertThat(r.getBody().path()).isEqualTo("/api/v1/x");
        assertThat(r.getBody().timestamp()).isNotNull();
        assertThat(r.getBody().details()).isEmpty();
    }

    @Test
    void businessRuleIs422() {
        assertThat(handler.handleApi(new BusinessRuleException("x"), req).getStatusCode().value()).isEqualTo(422);
    }

    @Test
    void insufficientFundsIs422() {
        assertThat(handler.handleApi(new InsufficientFundsException("x"), req).getStatusCode().value()).isEqualTo(422);
    }

    @Test
    void idempotencyConflictIs422() {
        assertThat(handler.handleApi(new IdempotencyConflictException(), req).getStatusCode().value()).isEqualTo(422);
    }

    @Test
    void invalidCredentialsIs401() {
        ResponseEntity<ApiError> r = handler.handleApi(new InvalidCredentialsException(), req);
        assertThat(r.getStatusCode().value()).isEqualTo(401);
        assertThat(r.getBody().message()).isEqualTo("invalid email or password");
    }

    @Test
    void forbiddenIs403() {
        assertThat(handler.handleApi(new ForbiddenException("no"), req).getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void emailAlreadyUsedIs409() {
        assertThat(handler.handleApi(new EmailAlreadyUsedException("dup"), req).getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void validationErrorsListEachField() throws Exception {
        BeanPropertyBindingResult br = new BeanPropertyBindingResult(new Object(), "body");
        br.addError(new FieldError("body", "amount", "amount must be greater than 0"));
        br.addError(new FieldError("body", "currency", "currency is required"));
        Method m = getClass().getDeclaredMethod("target", String.class);
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(new MethodParameter(m, 0), br);

        ResponseEntity<ApiError> r = handler.handleValidation(ex, req);

        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(r.getBody().message()).isEqualTo("validation failed");
        assertThat(r.getBody().details()).extracting(ApiError.FieldError::field)
                .containsExactlyInAnyOrder("amount", "currency");
    }

    @Test
    void malformedInputIs400() {
        ResponseEntity<ApiError> r = handler.handleBadInput(
                new MissingServletRequestParameterException("page", "int"), req);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(r.getBody().message()).isEqualTo("malformed request");
    }

    @Test
    void wrongMethodIs405() {
        ResponseEntity<ApiError> r = handler.handleMethod(new HttpRequestMethodNotSupportedException("PUT"), req);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
    }

    @Test
    void lockingFailuresAre409() {
        assertThat(handler.handleLock(new OptimisticLockingFailureException("x"), req).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(handler.handleLock(new PessimisticLockingFailureException("x"), req).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void dataIntegrityViolationIs409WithoutLeakingDetails() {
        ResponseEntity<ApiError> r = handler.handleIntegrity(
                new DataIntegrityViolationException("constraint uq_secret_name"), req);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(r.getBody().message()).doesNotContain("uq_secret_name");
    }

    @Test
    void unexpectedExceptionIs500AndHidesMessage() {
        ResponseEntity<ApiError> r = handler.handleUnexpected(new IllegalStateException("db password is hunter2"), req);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(r.getBody().message()).isEqualTo("something went wrong");
        assertThat(r.getBody().message()).doesNotContain("hunter2");
    }
}
