package com.example.wallet.controller;

import com.example.wallet.domain.TransactionStatus;
import com.example.wallet.domain.TransactionType;
import com.example.wallet.domain.User;
import com.example.wallet.dto.PageResponse;
import com.example.wallet.dto.TransactionDtos.DepositRequest;
import com.example.wallet.dto.TransactionDtos.OperationResult;
import com.example.wallet.dto.TransactionDtos.ReverseRequest;
import com.example.wallet.dto.TransactionDtos.TransactionResponse;
import com.example.wallet.dto.TransactionDtos.TransferRequest;
import com.example.wallet.dto.TransactionDtos.WithdrawRequest;
import com.example.wallet.service.WalletService;
import com.example.wallet.util.PageRequests;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/transactions")
public class TransactionController {

    static final Set<String> SORTABLE = Set.of("createdAt", "amount", "type", "status");
    static final String REPLAY_HEADER = "Idempotent-Replayed";

    private final WalletService walletService;

    public TransactionController(WalletService walletService) {
        this.walletService = walletService;
    }

    /** ADMIN only (SecurityConfig): simulated cash-in that funds an account. */
    @PostMapping("/deposit")
    public ResponseEntity<TransactionResponse> deposit(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody DepositRequest req,
            @AuthenticationPrincipal User caller) {
        return respond(walletService.deposit(caller, idempotencyKey, req));
    }

    @PostMapping("/withdraw")
    public ResponseEntity<TransactionResponse> withdraw(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody WithdrawRequest req,
            @AuthenticationPrincipal User caller) {
        return respond(walletService.withdraw(caller, idempotencyKey, req));
    }

    @PostMapping("/transfer")
    public ResponseEntity<TransactionResponse> transfer(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody TransferRequest req,
            @AuthenticationPrincipal User caller) {
        return respond(walletService.transfer(caller, idempotencyKey, req));
    }

    /** ADMIN only (SecurityConfig). The body is optional. */
    @PostMapping("/{id}/reverse")
    public ResponseEntity<TransactionResponse> reverse(
            @PathVariable("id") Long id,
            @Valid @RequestBody(required = false) ReverseRequest req,
            @AuthenticationPrincipal User caller) {
        return respond(walletService.reverse(caller, id, req == null ? null : req.reason()));
    }

    @GetMapping("/{id}")
    public TransactionResponse get(@PathVariable("id") Long id, @AuthenticationPrincipal User caller) {
        return walletService.get(id, caller);
    }

    /** My history. direction = ALL | IN | OUT; from/to are inclusive dates (yyyy-MM-dd). */
    @GetMapping
    public PageResponse<TransactionResponse> history(
            @RequestParam(name = "type", required = false) TransactionType type,
            @RequestParam(name = "status", required = false) TransactionStatus status,
            @RequestParam(name = "direction", required = false) String direction,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "sort", required = false) String sort,
            @AuthenticationPrincipal User caller) {
        return walletService.history(caller, type, status, direction, from, to,
                PageRequests.of(page, size, sort, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    /** 201 for a new transaction, 200 when the Idempotency-Key matched an earlier identical request. */
    private static ResponseEntity<TransactionResponse> respond(OperationResult result) {
        if (result.replayed()) {
            return ResponseEntity.ok().header(REPLAY_HEADER, "true").body(result.transaction());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result.transaction());
    }
}
