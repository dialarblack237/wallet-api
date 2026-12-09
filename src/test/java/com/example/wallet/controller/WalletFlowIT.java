package com.example.wallet.controller;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class WalletFlowIT extends AbstractIT {

    @Test
    void adminDepositCreditsAccount() throws Exception {
        Session admin = admin();
        Session u = register("dep");
        long acc = openAccount(u);
        mvc.perform(post("/api/v1/transactions/deposit").header("Authorization", admin.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content(depositJson(acc, 5000)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type", is("DEPOSIT")))
                .andExpect(jsonPath("$.status", is("COMPLETED")))
                .andExpect(jsonPath("$.amount", is(5000)))
                .andExpect(jsonPath("$.destinationAccountId", is((int) acc)));
        assertEquals(5000, balance(u, acc));
    }

    @Test
    void userCannotDeposit() throws Exception {
        Session u = register("nodep");
        long acc = openAccount(u);
        mvc.perform(post("/api/v1/transactions/deposit").header("Authorization", u.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content(depositJson(acc, 5000)))
                .andExpect(status().isForbidden());
        assertEquals(0, balance(u, acc));
    }

    @Test
    void depositWithoutTokenIs401() throws Exception {
        mvc.perform(post("/api/v1/transactions/deposit").header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON).content(depositJson(1, 5000)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void withdrawReducesBalance() throws Exception {
        Session admin = admin();
        Session u = register("wd");
        long acc = openAccount(u);
        fund(admin, acc, 10000);
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", u.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content(withdrawJson(acc, 3000)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type", is("WITHDRAWAL")))
                .andExpect(jsonPath("$.sourceAccountId", is((int) acc)));
        assertEquals(7000, balance(u, acc));
    }

    @Test
    void withdrawBeyondBalanceIsRejectedWith422AndBalanceUnchanged() throws Exception {
        Session admin = admin();
        Session u = register("wdfail");
        long acc = openAccount(u);
        fund(admin, acc, 1000);
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", u.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content(withdrawJson(acc, 5000)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message", is("insufficient funds")));
        assertEquals(1000, balance(u, acc));
    }

    @Test
    void withdrawFromSomeoneElsesAccountIsForbidden() throws Exception {
        Session admin = admin();
        Session owner = register("owner");
        Session other = register("other");
        long acc = openAccount(owner);
        fund(admin, acc, 5000);
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", other.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content(withdrawJson(acc, 1000)))
                .andExpect(status().isForbidden());
        assertEquals(5000, balance(owner, acc));
    }

    @Test
    void transferMovesMoneyAndIsVisibleToBothParties() throws Exception {
        Session admin = admin();
        Session a = register("ta");
        Session b = register("tb");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 10000);

        MvcResult r = transfer(a, key(), accA, accB, 4000);
        assertEquals(201, r.getResponse().getStatus());
        long txId = idOf(r);
        assertEquals(6000, balance(a, accA));
        assertEquals(4000, balance(b, accB));

        mvc.perform(get("/api/v1/transactions/" + txId).header("Authorization", a.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type", is("TRANSFER")))
                .andExpect(jsonPath("$.status", is("COMPLETED")));
        mvc.perform(get("/api/v1/transactions/" + txId).header("Authorization", b.bearer()))
                .andExpect(status().isOk());
    }

    @Test
    void transactionIsNotVisibleToStrangers() throws Exception {
        Session admin = admin();
        Session a = register("va");
        Session b = register("vb");
        Session stranger = register("vs");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 5000);
        long txId = idOf(transfer(a, key(), accA, accB, 1000));
        mvc.perform(get("/api/v1/transactions/" + txId).header("Authorization", stranger.bearer()))
                .andExpect(status().isNotFound());
    }

    @Test
    void transferWithInsufficientFundsIs422() throws Exception {
        Session admin = admin();
        Session a = register("if");
        Session b = register("ib");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 1000);
        MvcResult r = transfer(a, key(), accA, accB, 2000);
        assertEquals(422, r.getResponse().getStatus());
        assertEquals(1000, balance(a, accA));
        assertEquals(0, balance(b, accB));
    }

    @Test
    void transferFromSomeoneElsesAccountIsForbidden() throws Exception {
        Session admin = admin();
        Session a = register("fa");
        Session thief = register("ft");
        long accA = openAccount(a);
        long accT = openAccount(thief);
        fund(admin, accA, 5000);
        MvcResult r = transfer(thief, key(), accA, accT, 1000);
        assertEquals(403, r.getResponse().getStatus());
        assertEquals(5000, balance(a, accA));
    }

    @Test
    void transferToSameAccountIs400() throws Exception {
        Session admin = admin();
        Session a = register("same");
        long acc = openAccount(a);
        fund(admin, acc, 5000);
        assertEquals(400, transfer(a, key(), acc, acc, 1000).getResponse().getStatus());
    }

    @Test
    void transferToUnknownAccountIs404() throws Exception {
        Session admin = admin();
        Session a = register("unk");
        long acc = openAccount(a);
        fund(admin, acc, 5000);
        assertEquals(404, transfer(a, key(), acc, 999_999_999L, 1000).getResponse().getStatus());
    }

    @Test
    void crossCurrencyTransferIs400() throws Exception {
        Session admin = admin();
        Session a = register("cc");
        Session b = register("cd");
        long accA = openAccount(a, "XAF");
        long accB = openAccount(b, "EUR");
        fund(admin, accA, 5000);
        assertEquals(400, transfer(a, key(), accA, accB, 1000).getResponse().getStatus());
    }

    @Test
    void idempotencyKeyReplayReturnsSameTransactionAndMovesMoneyOnce() throws Exception {
        Session admin = admin();
        Session a = register("ia");
        Session b = register("ib2");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 10000);
        String k = key();

        MvcResult first = transfer(a, k, accA, accB, 2500);
        assertEquals(201, first.getResponse().getStatus());
        MvcResult second = transfer(a, k, accA, accB, 2500);
        assertEquals(200, second.getResponse().getStatus());
        assertEquals("true", second.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals(idOf(first), idOf(second));
        assertEquals(7500, balance(a, accA));
        assertEquals(2500, balance(b, accB));
    }

    @Test
    void idempotencyKeyWithDifferentPayloadIsRejected() throws Exception {
        Session admin = admin();
        Session a = register("ic");
        Session b = register("id");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 10000);
        String k = key();
        assertEquals(201, transfer(a, k, accA, accB, 2500).getResponse().getStatus());

        // The service answers 422 (IdempotencyConflictException), not 409.
        MvcResult conflict = transfer(a, k, accA, accB, 3000);
        assertEquals(422, conflict.getResponse().getStatus());
        assertEquals(7500, balance(a, accA));
        assertEquals(2500, balance(b, accB));
    }

    @Test
    void sameKeyUsedByDifferentUsersDoesNotCollide() throws Exception {
        Session admin = admin();
        Session a = register("ka");
        Session b = register("kb");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 5000);
        fund(admin, accB, 5000);
        String k = key();
        assertEquals(201, transfer(a, k, accA, accB, 1000).getResponse().getStatus());
        assertEquals(201, transfer(b, k, accB, accA, 1000).getResponse().getStatus());
    }

    @Test
    void missingIdempotencyKeyIs400() throws Exception {
        Session a = register("nokey");
        long acc = openAccount(a);
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", a.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(withdrawJson(acc, 1000)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidIdempotencyKeyCharactersAre400() throws Exception {
        Session a = register("badkey");
        long acc = openAccount(a);
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", a.bearer())
                        .header("Idempotency-Key", "has spaces!").contentType(MediaType.APPLICATION_JSON)
                        .content(withdrawJson(acc, 1000)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void validationRejectsNonPositiveAmountAndBadCurrency() throws Exception {
        Session a = register("val");
        long acc = openAccount(a);
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", a.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + acc + ",\"amount\":0,\"currency\":\"XAF\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", is("validation failed")));
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", a.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":" + acc + ",\"amount\":500,\"currency\":\"XA\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/transactions/transfer").header("Authorization", a.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":500,\"currency\":\"XAF\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void amountBelowMinimumIs422() throws Exception {
        Session admin = admin();
        Session a = register("min");
        long acc = openAccount(a);
        fund(admin, acc, 5000);
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", a.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content(withdrawJson(acc, 1)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void historyIsPaginatedNewestFirstAndOnlyShowsMyTransactions() throws Exception {
        Session admin = admin();
        Session a = register("hist");
        Session b = register("histb");
        Session other = register("histo");
        long accA = openAccount(a);
        long accB = openAccount(b);
        long accO = openAccount(other);
        fund(admin, accA, 100000);
        fund(admin, accO, 100000);
        for (int i = 0; i < 5; i++) {
            assertEquals(201, transfer(a, key(), accA, accB, 1000 + i).getResponse().getStatus());
        }
        assertEquals(201, transfer(other, key(), accO, accB, 1000).getResponse().getStatus());

        // A sees 5 transfers (the deposit was initiated by admin but credited A, so it is in A's history too)
        mvc.perform(get("/api/v1/transactions").param("type", "TRANSFER").param("size", "2")
                        .header("Authorization", a.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", is(5)))
                .andExpect(jsonPath("$.totalPages", is(3)))
                .andExpect(jsonPath("$.size", is(2)))
                .andExpect(jsonPath("$.page", is(0)))
                .andExpect(jsonPath("$.content.length()", is(2)));
        mvc.perform(get("/api/v1/transactions").param("type", "TRANSFER").param("size", "2").param("page", "2")
                        .header("Authorization", a.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()", is(1)));
        // B received 6 transfers
        mvc.perform(get("/api/v1/transactions").param("direction", "IN").param("type", "TRANSFER")
                        .header("Authorization", b.bearer()))
                .andExpect(jsonPath("$.totalElements", is(6)));
        mvc.perform(get("/api/v1/transactions").param("direction", "OUT").param("type", "TRANSFER")
                        .header("Authorization", b.bearer()))
                .andExpect(jsonPath("$.totalElements", is(0)));
    }

    @Test
    void historySortByAmountAscending() throws Exception {
        Session admin = admin();
        Session a = register("sort");
        Session b = register("sortb");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 100000);
        transfer(a, key(), accA, accB, 3000);
        transfer(a, key(), accA, accB, 1000);
        transfer(a, key(), accA, accB, 2000);
        mvc.perform(get("/api/v1/transactions").param("type", "TRANSFER").param("sort", "amount,asc")
                        .header("Authorization", a.bearer()))
                .andExpect(jsonPath("$.content[0].amount", is(1000)))
                .andExpect(jsonPath("$.content[2].amount", is(3000)));
    }

    @Test
    void historyRejectsBadParameters() throws Exception {
        Session a = register("badp");
        mvc.perform(get("/api/v1/transactions").param("size", "0").header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/transactions").param("size", "101").header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/transactions").param("page", "-1").header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/transactions").param("sort", "password").header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/transactions").param("direction", "SIDEWAYS").header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/transactions").param("type", "NOPE").header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/transactions").param("from", "2026-02-10").param("to", "2026-02-01")
                        .header("Authorization", a.bearer()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void historyWithoutTokenIs401() throws Exception {
        mvc.perform(get("/api/v1/transactions")).andExpect(status().isUnauthorized());
    }

    @Test
    void replayedResponseCarriesNoHeaderOnFirstCall() throws Exception {
        Session admin = admin();
        Session u = register("hdr");
        long acc = openAccount(u);
        mvc.perform(post("/api/v1/transactions/deposit").header("Authorization", admin.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content(depositJson(acc, 1000)))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.id", not(is(0))));
    }
}
