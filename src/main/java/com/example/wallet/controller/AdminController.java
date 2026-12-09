package com.example.wallet.controller;

import com.example.wallet.dto.AccountDtos.AccountResponse;
import com.example.wallet.dto.PageResponse;
import com.example.wallet.dto.StatementDtos.ReconciliationReport;
import com.example.wallet.service.AccountService;
import com.example.wallet.service.ReconciliationService;
import com.example.wallet.util.PageRequests;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

/** Everything under /api/v1/admin requires the ADMIN role (SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "balance", "currency", "status");

    private final AccountService accountService;
    private final ReconciliationService reconciliationService;

    public AdminController(AccountService accountService, ReconciliationService reconciliationService) {
        this.accountService = accountService;
        this.reconciliationService = reconciliationService;
    }

    @GetMapping("/accounts")
    public PageResponse<AccountResponse> accounts(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "sort", required = false) String sort) {
        return accountService.listAll(
                PageRequests.of(page, size, sort, SORTABLE, Sort.by(Sort.Direction.ASC, "createdAt")));
    }

    @PostMapping("/accounts/{id}/freeze")
    public AccountResponse freeze(@PathVariable("id") Long id) {
        return accountService.freeze(id);
    }

    @PostMapping("/accounts/{id}/unfreeze")
    public AccountResponse unfreeze(@PathVariable("id") Long id) {
        return accountService.unfreeze(id);
    }

    @GetMapping("/reconciliation")
    public ReconciliationReport reconciliation() {
        return reconciliationService.check();
    }
}
