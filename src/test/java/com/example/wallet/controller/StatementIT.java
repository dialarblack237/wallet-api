package com.example.wallet.controller;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class StatementIT extends AbstractIT {

    private static final ZoneId ZONE = ZoneId.of("Africa/Douala");

    private static String today() {
        return LocalDate.now(ZONE).toString();
    }

    private static String daysFromToday(int days) {
        return LocalDate.now(ZONE).plusDays(days).toString();
    }

    @Test
    void statementTotalsMatchActivityAndClosingEqualsBalance() throws Exception {
        Session admin = admin();
        Session a = register("sa");
        Session b = register("sb");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 10000);
        transfer(a, key(), accA, accB, 3000);
        transfer(a, key(), accA, accB, 1500);

        mvc.perform(get("/api/v1/statements/" + accA).param("from", daysFromToday(-1)).param("to", daysFromToday(1))
                        .header("Authorization", a.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId", is((int) accA)))
                .andExpect(jsonPath("$.currency", is("XAF")))
                .andExpect(jsonPath("$.openingBalance", is(0)))
                .andExpect(jsonPath("$.totalCredits", is(10000)))
                .andExpect(jsonPath("$.totalDebits", is(4500)))
                .andExpect(jsonPath("$.closingBalance", is(5500)))
                .andExpect(jsonPath("$.entries.totalElements", is(3)))
                .andExpect(jsonPath("$.entries.content[0].direction", is("CREDIT")))
                .andExpect(jsonPath("$.entries.content[2].balanceAfter", is(5500)));
    }

    @Test
    void statementEntriesArePaginated() throws Exception {
        Session admin = admin();
        Session a = register("sp");
        Session b = register("spb");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 10000);
        for (int i = 0; i < 4; i++) {
            transfer(a, key(), accA, accB, 1000);
        }
        mvc.perform(get("/api/v1/statements/" + accA).param("from", today()).param("to", today())
                        .param("size", "2").header("Authorization", a.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries.size", is(2)))
                .andExpect(jsonPath("$.entries.totalElements", is(5)))
                .andExpect(jsonPath("$.entries.totalPages", is(3)))
                .andExpect(jsonPath("$.entries.content.length()", is(2)));
    }

    @Test
    void rangeInTheFutureHasOpeningBalanceAndNoEntries() throws Exception {
        Session admin = admin();
        Session a = register("sf");
        long accA = openAccount(a);
        fund(admin, accA, 7000);
        mvc.perform(get("/api/v1/statements/" + accA).param("from", daysFromToday(10)).param("to", daysFromToday(12))
                        .header("Authorization", a.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openingBalance", is(7000)))
                .andExpect(jsonPath("$.totalCredits", is(0)))
                .andExpect(jsonPath("$.totalDebits", is(0)))
                .andExpect(jsonPath("$.closingBalance", is(7000)))
                .andExpect(jsonPath("$.entries.totalElements", is(0)));
    }

    @Test
    void anotherUserGets404() throws Exception {
        Session a = register("so");
        Session other = register("sx");
        long accA = openAccount(a);
        mvc.perform(get("/api/v1/statements/" + accA).param("from", today()).param("to", today())
                        .header("Authorization", other.bearer()))
                .andExpect(status().isNotFound());
    }

    @Test
    void adminCanReadAnyStatement() throws Exception {
        Session a = register("sy");
        long accA = openAccount(a);
        mvc.perform(get("/api/v1/statements/" + accA).param("from", today()).param("to", today())
                        .header("Authorization", admin().bearer()))
                .andExpect(status().isOk());
    }

    @Test
    void missingOrInvalidDatesAre400() throws Exception {
        Session a = register("sd");
        long accA = openAccount(a);
        mvc.perform(get("/api/v1/statements/" + accA).header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/statements/" + accA).param("from", "not-a-date").param("to", today())
                        .header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/statements/" + accA).param("from", daysFromToday(2)).param("to", daysFromToday(1))
                        .header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownAccountIs404() throws Exception {
        Session a = register("su");
        mvc.perform(get("/api/v1/statements/999999999").param("from", today()).param("to", today())
                        .header("Authorization", a.bearer()))
                .andExpect(status().isNotFound());
    }

    @Test
    void withoutTokenIs401() throws Exception {
        mvc.perform(get("/api/v1/statements/1").param("from", today()).param("to", today()))
                .andExpect(status().isUnauthorized());
    }
}
