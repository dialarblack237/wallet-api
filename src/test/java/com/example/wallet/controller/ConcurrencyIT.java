package com.example.wallet.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class ConcurrencyIT extends AbstractIT {

    private static final int PER_DIRECTION = 10;

    @Test
    @Timeout(60)
    void oppositeDirectionTransfersDoNotDeadlockAndConserveTotal() throws Exception {
        Session admin = admin();
        Session a = register("cca");
        Session b = register("ccb");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 100000);
        fund(admin, accB, 100000);
        long total = balance(a, accA) + balance(b, accB);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < PER_DIRECTION; i++) {
                results.add(pool.submit(task(start, a, accA, accB, 1000)));
                results.add(pool.submit(task(start, b, accB, accA, 700)));
            }
            start.countDown();
            for (Future<Integer> f : results) {
                int s = f.get(30, TimeUnit.SECONDS);
                assertEquals(201, s, "every transfer is fundable, so each must succeed");
            }
        } finally {
            pool.shutdownNow();
        }

        long expectedA = 100000 - PER_DIRECTION * 1000L + PER_DIRECTION * 700L;
        long expectedB = 100000 + PER_DIRECTION * 1000L - PER_DIRECTION * 700L;
        assertEquals(expectedA, balance(a, accA));
        assertEquals(expectedB, balance(b, accB));
        assertEquals(total, balance(a, accA) + balance(b, accB));

        mvc.perform(get("/api/v1/admin/reconciliation").header("Authorization", admin.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consistent").value(true));
    }

    @Test
    @Timeout(60)
    void parallelSpendingNeverOverdrawsTheAccount() throws Exception {
        Session admin = admin();
        Session a = register("ccs");
        Session b = register("ccd");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 5000);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < 12; i++) {
                results.add(pool.submit(task(start, a, accA, accB, 1000)));
            }
            start.countDown();
            int ok = 0;
            for (Future<Integer> f : results) {
                int s = f.get(30, TimeUnit.SECONDS);
                assertTrue(s == 201 || s == 422 || s == 409, "unexpected status " + s);
                if (s == 201) {
                    ok++;
                }
            }
            assertEquals(5, ok, "exactly five 1000-unit transfers fit in a 5000 balance");
        } finally {
            pool.shutdownNow();
        }
        assertEquals(0, balance(a, accA));
        assertEquals(5000, balance(b, accB));
    }

    @Test
    @Timeout(60)
    void sameIdempotencyKeyInParallelMovesMoneyOnce() throws Exception {
        Session admin = admin();
        Session a = register("cci");
        Session b = register("ccj");
        long accA = openAccount(a);
        long accB = openAccount(b);
        fund(admin, accA, 10000);
        String k = key();

        ExecutorService pool = Executors.newFixedThreadPool(6);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < 6; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return transfer(a, k, accA, accB, 1000).getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> f : results) {
                int s = f.get(30, TimeUnit.SECONDS);
                // 201 first, 200 replay; a racing duplicate may lose on the unique key (409)
                assertTrue(s == 201 || s == 200 || s == 409, "unexpected status " + s);
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(9000, balance(a, accA));
        assertEquals(1000, balance(b, accB));
    }

    private Callable<Integer> task(CountDownLatch start, Session s, long from, long to, long amount) {
        return () -> {
            start.await();
            return transfer(s, key(), from, to, amount).getResponse().getStatus();
        };
    }
}
