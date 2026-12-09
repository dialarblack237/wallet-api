package com.example.wallet.controller;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

class AdminReconciliationIT extends AbstractIT {

    @Test
    void adminGetsConsistentReportAfterActivity() throws Exception {
        Session admin = admin();
        Session a = register("rca");
        Session b = register("rcb");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 9000);
        transfer(a, key(), accA, accB, 2000);

        mvc.perform(get("/api/v1/admin/reconciliation").header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consistent", is(true)))
                .andExpect(jsonPath("$.accountsChecked").isNumber())
                .andExpect(jsonPath("$.checkedAt", notNullValue()))
                .andExpect(jsonPath("$.mismatches.length()", is(0)));
    }

    @Test
    void userGets403() throws Exception {
        Session u = register("rcu");
        mvc.perform(get("/api/v1/admin/reconciliation").header("Authorization", u.bearer()))
                .andExpect(status().isForbidden());
    }

    @Test
    void noTokenGets401() throws Exception {
        mvc.perform(get("/api/v1/admin/reconciliation")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminAccountListingIsAdminOnlyAndPaginated() throws Exception {
        Session admin = admin();
        Session u = register("rcl");
        openAccount(u);
        mvc.perform(get("/api/v1/admin/accounts").header("Authorization", u.bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/accounts").param("size", "1").header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size", is(1)))
                .andExpect(jsonPath("$.content.length()", is(1)));
    }

    @Test
    void frozenAccountCannotWithdrawUntilUnfrozen() throws Exception {
        Session admin = admin();
        Session u = register("rcf");
        long acc = openAccount(u);
        fund(admin, acc, 5000);

        mvc.perform(post("/api/v1/admin/accounts/" + acc + "/freeze").header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("FROZEN")));
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", u.bearer())
                        .header("Idempotency-Key", key()).contentType("application/json")
                        .content(withdrawJson(acc, 1000)))
                .andExpect(status().isUnprocessableEntity());
        assertEquals(5000, balance(u, acc));

        mvc.perform(post("/api/v1/admin/accounts/" + acc + "/unfreeze").header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")));
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", u.bearer())
                        .header("Idempotency-Key", key()).contentType("application/json")
                        .content(withdrawJson(acc, 1000)))
                .andExpect(status().isCreated());
    }

    @Test
    void userCannotFreezeAccounts() throws Exception {
        Session u = register("rcz");
        long acc = openAccount(u);
        mvc.perform(post("/api/v1/admin/accounts/" + acc + "/freeze").header("Authorization", u.bearer()))
                .andExpect(status().isForbidden());
    }
}
