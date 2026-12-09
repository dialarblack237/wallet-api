package com.example.wallet.controller;

import com.example.wallet.domain.User;
import com.example.wallet.dto.AccountDtos.AccountResponse;
import com.example.wallet.dto.AccountDtos.CreateAccountRequest;
import com.example.wallet.service.AccountService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    /** Opens my wallet for a currency (body optional: default XAF). */
    @PostMapping
    public ResponseEntity<AccountResponse> create(@Valid @RequestBody(required = false) CreateAccountRequest req,
                                                  @AuthenticationPrincipal User caller) {
        String currency = req == null ? null : req.currency();
        return ResponseEntity.status(HttpStatus.CREATED).body(accountService.create(caller, currency));
    }

    @GetMapping
    public List<AccountResponse> mine(@AuthenticationPrincipal User caller) {
        return accountService.listMine(caller);
    }

    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable("id") Long id, @AuthenticationPrincipal User caller) {
        return accountService.get(id, caller);
    }

    /** Closes my empty account (final). */
    @PostMapping("/{id}/close")
    public AccountResponse close(@PathVariable("id") Long id, @AuthenticationPrincipal User caller) {
        return accountService.close(id, caller);
    }
}
