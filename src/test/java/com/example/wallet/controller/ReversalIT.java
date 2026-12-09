package com.example.wallet.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class ReversalIT extends AbstractIT {

    @Test
    void adminReversesTransferAndMoneyGoesBack() throws Exception {
        Session admin = admin();
        Session a = register("ra");
        Session b = register("rb");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 10000);
        long txId = idOf(transfer(a, key(), accA, accB, 4000));

        mvc.perform(post("/api/v1/transactions/" + txId + "/reverse").header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"customer request\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type", is("REVERSAL")))
                .andExpect(jsonPath("$.reversalOfId", is((int) txId)))
                .andExpect(jsonPath("$.sourceAccountId", is((int) accB)))
                .andExpect(jsonPath("$.destinationAccountId", is((int) accA)))
                .andExpect(jsonPath("$.description", containsString("customer request")));

        assertEquals(10000, balance(a, accA));
        assertEquals(0, balance(b, accB));
        mvc.perform(get("/api/v1/transactions/" + txId).header("Authorization", a.bearer()))
                .andExpect(jsonPath("$.status", is("REVERSED")));
    }

    @Test
    void reversalBodyIsOptional() throws Exception {
        Session admin = admin();
        Session a = register("rn");
        Session b = register("rm");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 5000);
        long txId = idOf(transfer(a, key(), accA, accB, 1000));
        mvc.perform(post("/api/v1/transactions/" + txId + "/reverse").header("Authorization", admin.bearer()))
                .andExpect(status().isCreated());
        assertEquals(5000, balance(a, accA));
    }

    @Test
    void secondReversalDoesNotMoveMoneyAgain() throws Exception {
        Session admin = admin();
        Session a = register("rd");
        Session b = register("re");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 10000);
        long txId = idOf(transfer(a, key(), accA, accB, 4000));

        MvcResult first = mvc.perform(post("/api/v1/transactions/" + txId + "/reverse")
                .header("Authorization", admin.bearer())).andReturn();
        assertEquals(201, first.getResponse().getStatus());
        MvcResult second = mvc.perform(post("/api/v1/transactions/" + txId + "/reverse")
                .header("Authorization", admin.bearer())).andReturn();

        // Same admin => same implicit idempotency key "reversal:<id>" => replay (200), never a second reversal.
        // A different admin would reach the "already reversed" branch and get 409.
        int s = second.getResponse().getStatus();
        assertEquals(true, s == 200 || s == 409, "unexpected status " + s);
        if (s == 200) {
            assertEquals(idOf(first), idOf(second));
        }
        assertEquals(10000, balance(a, accA));
        assertEquals(0, balance(b, accB));
    }

    @Test
    void reversalByAnotherAdminOfAlreadyReversedTransferIs409() throws Exception {
        Session admin = admin();
        Session a = register("rx");
        Session b = register("ry");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 10000);
        long txId = idOf(transfer(a, key(), accA, accB, 4000));
        assertEquals(201, mvc.perform(post("/api/v1/transactions/" + txId + "/reverse")
                .header("Authorization", admin.bearer())).andReturn().getResponse().getStatus());

        // promote a second user to admin
        Session admin2 = register("admin2");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/v1/users/" + admin2.id() + "/role").header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/transactions/" + txId + "/reverse").header("Authorization", admin2.bearer()))
                .andExpect(status().isConflict());
        assertEquals(10000, balance(a, accA));
    }

    @Test
    void regularUserCannotReverseEvenOwnTransfer() throws Exception {
        Session admin = admin();
        Session a = register("rf");
        Session b = register("rg");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 5000);
        long txId = idOf(transfer(a, key(), accA, accB, 1000));
        mvc.perform(post("/api/v1/transactions/" + txId + "/reverse").header("Authorization", a.bearer()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/transactions/" + txId + "/reverse").header("Authorization", b.bearer()))
                .andExpect(status().isForbidden());
        assertEquals(4000, balance(a, accA));
        assertEquals(1000, balance(b, accB));
    }

    @Test
    void reverseWithoutTokenIs401() throws Exception {
        mvc.perform(post("/api/v1/transactions/1/reverse")).andExpect(status().isUnauthorized());
    }

    @Test
    void reverseUnknownTransactionIs404() throws Exception {
        mvc.perform(post("/api/v1/transactions/999999999/reverse").header("Authorization", admin().bearer()))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlyTransfersCanBeReversed() throws Exception {
        Session admin = admin();
        Session a = register("rh");
        long acc = openAccount(a);
        MvcResult dep = mvc.perform(post("/api/v1/transactions/deposit").header("Authorization", admin.bearer())
                .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                .content(depositJson(acc, 5000))).andReturn();
        long depId = idOf(dep);
        mvc.perform(post("/api/v1/transactions/" + depId + "/reverse").header("Authorization", admin.bearer()))
                .andExpect(status().isUnprocessableEntity());
        assertEquals(5000, balance(a, acc));
    }

    @Test
    void reversalFailsWhenReceiverNoLongerHoldsTheAmount() throws Exception {
        Session admin = admin();
        Session a = register("ri");
        Session b = register("rj");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 5000);
        long txId = idOf(transfer(a, key(), accA, accB, 5000));
        // B spends the money
        mvc.perform(post("/api/v1/transactions/withdraw").header("Authorization", b.bearer())
                        .header("Idempotency-Key", key()).contentType(MediaType.APPLICATION_JSON)
                        .content(withdrawJson(accB, 4000)))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/transactions/" + txId + "/reverse").header("Authorization", admin.bearer()))
                .andExpect(status().isUnprocessableEntity());
        assertEquals(1000, balance(b, accB));
        assertEquals(0, balance(a, accA));
    }

    @Test
    void reversalReconcilesWithLedger() throws Exception {
        Session admin = admin();
        Session a = register("rk");
        Session b = register("rl");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 5000);
        long txId = idOf(transfer(a, key(), accA, accB, 2000));
        mvc.perform(post("/api/v1/transactions/" + txId + "/reverse").header("Authorization", admin.bearer()))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/admin/reconciliation").header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consistent", is(true)));
    }
}
