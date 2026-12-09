package com.example.wallet.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.wallet.exception.BusinessRuleException;
import com.example.wallet.exception.InsufficientFundsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AccountTest {

    private Account account;

    @BeforeEach
    void setUp() {
        account = new Account(new User("a@x.com", "pw", "A"), "XAF");
    }

    @Test
    void newAccountIsActiveWithZeroBalance() {
        assertThat(account.getBalance()).isZero();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.isActive()).isTrue();
        assertThat(account.getCurrency()).isEqualTo("XAF");
    }

    @Test
    void creditIncreasesBalance() {
        account.credit(500);
        account.credit(250);
        assertThat(account.getBalance()).isEqualTo(750);
    }

    @Test
    void creditRejectsZeroAndNegative() {
        assertThatThrownBy(() -> account.credit(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> account.credit(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThat(account.getBalance()).isZero();
    }

    @Test
    void creditOverflowThrows() {
        account.credit(Long.MAX_VALUE);
        assertThatThrownBy(() -> account.credit(1)).isInstanceOf(ArithmeticException.class);
        assertThat(account.getBalance()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void debitDecreasesBalance() {
        account.credit(1000);
        account.debit(400);
        assertThat(account.getBalance()).isEqualTo(600);
    }

    @Test
    void debitCanEmptyTheAccount() {
        account.credit(100);
        account.debit(100);
        assertThat(account.getBalance()).isZero();
    }

    @Test
    void debitBeyondBalanceThrowsAndKeepsBalance() {
        account.credit(100);
        assertThatThrownBy(() -> account.debit(101)).isInstanceOf(InsufficientFundsException.class);
        assertThat(account.getBalance()).isEqualTo(100);
    }

    @Test
    void debitRejectsNonPositive() {
        account.credit(100);
        assertThatThrownBy(() -> account.debit(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> account.debit(-5)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void freezeAndUnfreeze() {
        account.freeze();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.FROZEN);
        assertThat(account.isActive()).isFalse();
        account.unfreeze();
        assertThat(account.isActive()).isTrue();
    }

    @Test
    void freezeTwiceFails() {
        account.freeze();
        assertThatThrownBy(account::freeze).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void unfreezeActiveFails() {
        assertThatThrownBy(account::unfreeze).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void closeRequiresZeroBalance() {
        account.credit(1);
        assertThatThrownBy(account::close).isInstanceOf(BusinessRuleException.class);
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void closeEmptyAccountSucceedsAndIsFinal() {
        account.close();
        assertThat(account.getStatus()).isEqualTo(AccountStatus.CLOSED);
        assertThatThrownBy(account::close).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(account::freeze).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(account::unfreeze).isInstanceOf(BusinessRuleException.class);
    }
}
