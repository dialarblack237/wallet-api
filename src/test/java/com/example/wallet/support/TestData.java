package com.example.wallet.support;

import com.example.wallet.domain.Account;
import com.example.wallet.domain.Role;
import com.example.wallet.domain.User;
import org.springframework.test.util.ReflectionTestUtils;

/** Builders for unit tests: entities get ids by reflection because there is no database. */
public final class TestData {

    private TestData() {}

    public static User user(long id, String email, Role role) {
        User u = new User(email, "hash", "User " + id);
        u.setRole(role);
        ReflectionTestUtils.setField(u, "id", id);
        return u;
    }

    public static Account account(long id, User owner, String currency, long balance) {
        Account a = new Account(owner, currency);
        ReflectionTestUtils.setField(a, "id", id);
        if (balance > 0) {
            a.credit(balance);
        }
        return a;
    }

    public static <T> T withId(T entity, long id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}
