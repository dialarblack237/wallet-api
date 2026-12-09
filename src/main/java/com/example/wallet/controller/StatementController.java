package com.example.wallet.controller;

import com.example.wallet.domain.User;
import com.example.wallet.dto.StatementDtos.StatementResponse;
import com.example.wallet.service.StatementService;
import com.example.wallet.util.PageRequests;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/statements")
public class StatementController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "amount");

    private final StatementService statementService;

    public StatementController(StatementService statementService) {
        this.statementService = statementService;
    }

    /** Statement of one account for [from, to] (inclusive dates, yyyy-MM-dd). Owner or ADMIN. */
    @GetMapping("/{accountId}")
    public StatementResponse statement(
            @PathVariable("accountId") Long accountId,
            @RequestParam(name = "from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "50") int size,
            @RequestParam(name = "sort", required = false) String sort,
            @AuthenticationPrincipal User caller) {
        return statementService.statement(caller, accountId, from, to,
                PageRequests.of(page, size, sort, SORTABLE, Sort.by(Sort.Direction.ASC, "createdAt")));
    }
}
