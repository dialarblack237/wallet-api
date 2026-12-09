package com.example.wallet.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.wallet.config.WalletProperties;
import com.example.wallet.domain.Account;
import com.example.wallet.domain.AccountStatus;
import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import com.example.wallet.dto.AccountDtos.AccountResponse;
import com.example.wallet.dto.PageResponse;
import com.example.wallet.exception.BadRequestException;
import com.example.wallet.exception.BusinessRuleException;
import com.example.wallet.exception.ConflictException;
import com.example.wallet.exception.ResourceNotFoundException;
import com.example.wallet.repository.AccountRepository;
import com.example.wallet.support.TestData;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AccountServiceTest {

    @Mock AccountRepository accounts;

    private AccountService service;
    private User alice;
    private User bob;
    private User admin;

    @BeforeEach
    void setUp() {
        WalletProperties props = new WalletProperties("Africa/Douala", "XAF", List.of("XAF", "EUR"), 100, 1_000_000, 5_000_000);
        service = new AccountService(accounts, props);
        alice = TestData.user(2, "alice@x.com", Role.USER);
        bob = TestData.user(3, "bob@x.com", Role.USER);
        admin = TestData.user(1, "admin@x.com", Role.ADMIN);
        when(accounts.saveAndFlush(any(Account.class))).thenAnswer(inv -> TestData.withId(inv.getArgument(0), 10L));
    }

    @Test
    void createUsesDefaultCurrencyWhenMissing() {
        AccountResponse r = service.create(alice, null);
        assertThat(r.currency()).isEqualTo("XAF");
        assertThat(r.balance()).isZero();
        assertThat(r.status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(r.ownerId()).isEqualTo(2L);
        assertThat(r.id()).isEqualTo(10L);
    }

    @Test
    void createUsesDefaultCurrencyWhenBlank() {
        assertThat(service.create(alice, "  ").currency()).isEqualTo("XAF");
    }

    @Test
    void createNormalizesCurrencyCase() {
        assertThat(service.create(alice, " eur ").currency()).isEqualTo("EUR");
    }

    @Test
    void createRejectsUnsupportedCurrency() {
        assertThatThrownBy(() -> service.create(alice, "JPY"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("unsupported currency");
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void createRejectsSecondAccountInSameCurrency() {
        when(accounts.existsByOwnerIdAndCurrency(2L, "XAF")).thenReturn(true);
        assertThatThrownBy(() -> service.create(alice, "XAF")).isInstanceOf(ConflictException.class);
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void listMineMapsAccountsInRepositoryOrder() {
        when(accounts.findByOwnerIdOrderByIdAsc(2L)).thenReturn(List.of(
                TestData.account(1, alice, "XAF", 100), TestData.account(2, alice, "EUR", 0)));
        List<AccountResponse> list = service.listMine(alice);
        assertThat(list).extracting(AccountResponse::id).containsExactly(1L, 2L);
        assertThat(list.get(0).balance()).isEqualTo(100);
    }

    @Test
    void getReturnsOwnAccount() {
        when(accounts.findById(5L)).thenReturn(Optional.of(TestData.account(5, alice, "XAF", 10)));
        assertThat(service.get(5L, alice).id()).isEqualTo(5L);
    }

    @Test
    void getAllowsAdmin() {
        when(accounts.findById(5L)).thenReturn(Optional.of(TestData.account(5, alice, "XAF", 10)));
        assertThat(service.get(5L, admin).ownerId()).isEqualTo(2L);
    }

    @Test
    void getHidesOthersAccountAs404() {
        when(accounts.findById(5L)).thenReturn(Optional.of(TestData.account(5, alice, "XAF", 10)));
        assertThatThrownBy(() -> service.get(5L, bob)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getUnknownIs404() {
        when(accounts.findById(5L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.get(5L, alice)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void closeEmptyAccountByOwner() {
        Account acc = TestData.account(5, alice, "XAF", 0);
        when(accounts.findById(5L)).thenReturn(Optional.of(acc));
        when(accounts.findByIdForUpdate(5L)).thenReturn(Optional.of(acc));
        assertThat(service.close(5L, alice).status()).isEqualTo(AccountStatus.CLOSED);
    }

    @Test
    void closeAccountWithBalanceIsRejected() {
        Account acc = TestData.account(5, alice, "XAF", 50);
        when(accounts.findById(5L)).thenReturn(Optional.of(acc));
        when(accounts.findByIdForUpdate(5L)).thenReturn(Optional.of(acc));
        assertThatThrownBy(() -> service.close(5L, alice)).isInstanceOf(BusinessRuleException.class);
        assertThat(acc.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void closeByStrangerIs404AndDoesNotLock() {
        Account acc = TestData.account(5, alice, "XAF", 0);
        when(accounts.findById(5L)).thenReturn(Optional.of(acc));
        assertThatThrownBy(() -> service.close(5L, bob)).isInstanceOf(ResourceNotFoundException.class);
        verify(accounts, never()).findByIdForUpdate(any());
    }

    @Test
    void freezeAndUnfreeze() {
        Account acc = TestData.account(5, alice, "XAF", 10);
        when(accounts.findByIdForUpdate(5L)).thenReturn(Optional.of(acc));
        assertThat(service.freeze(5L).status()).isEqualTo(AccountStatus.FROZEN);
        assertThat(service.unfreeze(5L).status()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void freezeUnknownIs404() {
        when(accounts.findByIdForUpdate(5L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.freeze(5L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.unfreeze(5L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void freezeAlreadyFrozenIsRejected() {
        Account acc = TestData.account(5, alice, "XAF", 10);
        acc.freeze();
        when(accounts.findByIdForUpdate(5L)).thenReturn(Optional.of(acc));
        assertThatThrownBy(() -> service.freeze(5L)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void listAllMapsPage() {
        Pageable p = PageRequest.of(0, 5);
        when(accounts.findAll(p)).thenReturn(new PageImpl<>(List.of(TestData.account(1, alice, "XAF", 1)), p, 1));
        PageResponse<AccountResponse> page = service.listAll(p);
        assertThat(page.content()).hasSize(1);
        assertThat(page.totalPages()).isEqualTo(1);
    }
}
