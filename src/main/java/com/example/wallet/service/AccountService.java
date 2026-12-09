package com.example.wallet.service;

import com.example.wallet.config.WalletProperties;
import com.example.wallet.domain.Account;
import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import com.example.wallet.dto.AccountDtos.AccountResponse;
import com.example.wallet.dto.PageResponse;
import com.example.wallet.exception.BadRequestException;
import com.example.wallet.exception.ConflictException;
import com.example.wallet.exception.ResourceNotFoundException;
import com.example.wallet.repository.AccountRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class AccountService {

    private final AccountRepository accounts;
    private final WalletProperties props;

    public AccountService(AccountRepository accounts, WalletProperties props) {
        this.accounts = accounts;
        this.props = props;
    }

    /** Opens the caller's wallet for a currency (default XAF). One wallet per user per currency. */
    @Transactional
    public AccountResponse create(User caller, String currency) {
        String code = (currency == null || currency.isBlank())
                ? props.defaultCurrency()
                : currency.trim().toUpperCase(Locale.ROOT);
        if (!props.currencies().contains(code)) {
            throw new BadRequestException("unsupported currency '" + code + "'. Supported: "
                    + String.join(", ", props.currencies()));
        }
        if (accounts.existsByOwnerIdAndCurrency(caller.getId(), code)) {
            throw new ConflictException("you already have a " + code + " account");
        }
        Account saved = accounts.saveAndFlush(new Account(caller, code));
        return AccountResponse.of(saved);
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> listMine(User caller) {
        return accounts.findByOwnerIdOrderByIdAsc(caller.getId()).stream()
                .map(AccountResponse::of).toList();
    }

    /** Owner or ADMIN. Anyone else gets 404, so account ids do not leak. */
    @Transactional(readOnly = true)
    public AccountResponse get(Long id, User caller) {
        return AccountResponse.of(visible(id, caller));
    }

    /** The owner closes an empty account. CLOSED is final. */
    @Transactional
    public AccountResponse close(Long id, User caller) {
        visibleOwnerOrAdmin(id, caller);
        Account account = accounts.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        account.close();
        return AccountResponse.of(account);
    }

    @Transactional
    public AccountResponse freeze(Long id) {
        Account account = accounts.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        account.freeze();
        return AccountResponse.of(account);
    }

    @Transactional
    public AccountResponse unfreeze(Long id) {
        Account account = accounts.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        account.unfreeze();
        return AccountResponse.of(account);
    }

    @Transactional(readOnly = true)
    public PageResponse<AccountResponse> listAll(Pageable pageable) {
        return PageResponse.of(accounts.findAll(pageable).map(AccountResponse::of));
    }

    private Account visible(Long id, User caller) {
        return visibleOwnerOrAdmin(id, caller);
    }

    private Account visibleOwnerOrAdmin(Long id, User caller) {
        Account account = accounts.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        boolean owner = account.getOwner().getId().equals(caller.getId());
        if (!owner && caller.getRole() != Role.ADMIN) {
            throw new ResourceNotFoundException("Account not found");
        }
        return account;
    }
}
