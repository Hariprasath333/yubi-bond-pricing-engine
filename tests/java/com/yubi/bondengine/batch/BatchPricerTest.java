package com.yubi.bondengine.batch;

import com.yubi.bondengine.TestBonds;
import com.yubi.bondengine.core.pricing.BondPricer;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import com.yubi.bondengine.core.pricing.ZeroCurve;
import com.yubi.bondengine.eval.SyntheticBonds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BatchPricerTest {

    private static final ZeroCurve CURVE = new ZeroCurve(new double[]{1, 5, 30}, new double[]{0.06, 0.065, 0.07});

    @Test
    @DisplayName("Parallel output == sequential output, bit for bit, in input order")
    void deterministicParallel() {
        List<BatchPricer.Request> reqs = SyntheticBonds.requests(99, 20_000, CURVE);
        try (BatchPricer batch = new BatchPricer(new BondPricer(), 8)) {
            List<BatchPricer.Outcome> seq = batch.priceSequential(reqs);
            List<BatchPricer.Outcome> par = batch.priceAll(reqs);
            assertEquals(seq.size(), par.size());
            for (int i = 0; i < seq.size(); i++) {
                assertEquals(i, par.get(i).index());
                assertEquals(reqs.get(i).bond().id(), par.get(i).bondId());
                assertEquals(seq.get(i).result(), par.get(i).result());
                assertEquals(seq.get(i).error(), par.get(i).error());
            }
        }
    }

    @Test
    @DisplayName("One bad request never fails the batch (error isolation)")
    void errorIsolation() {
        var good = TestBonds.bullet("GOOD", 0.07).build();
        List<BatchPricer.Request> reqs = new ArrayList<>();
        for (int i = 0; i < 1_000; i++) {
            LocalDate s = i % 10 == 0 ? LocalDate.of(2035, 1, 1) : LocalDate.of(2024, 3, 1); // every 10th invalid
            reqs.add(new BatchPricer.Request(good, s, Quote.yield(0.07), null, false));
        }
        try (BatchPricer batch = new BatchPricer(new BondPricer(), 4)) {
            List<BatchPricer.Outcome> out = batch.priceAll(reqs);
            for (int i = 0; i < out.size(); i++) {
                assertEquals(i % 10 != 0, out.get(i).success());
                if (i % 10 == 0) {
                    assertNotNull(out.get(i).error());
                }
            }
        }
    }

    @Test
    @DisplayName("Shared pricer + schedule cache under 16 racing threads gives identical results")
    void cacheRace() throws Exception {
        BondPricer shared = new BondPricer();
        List<BatchPricer.Request> reqs = SyntheticBonds.requests(5, 2_000, null);
        List<PricingResult> expected = new ArrayList<>();
        BondPricer reference = new BondPricer();
        for (BatchPricer.Request r : reqs) {
            expected.add(safePrice(reference, r));
        }
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int t = 0; t < 16; t++) {
            futures.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < reqs.size(); i++) {
                    PricingResult got = safePrice(shared, reqs.get(i));
                    if (expected.get(i) == null ? got != null : !expected.get(i).equals(got)) {
                        return false;
                    }
                }
                return true;
            }));
        }
        start.countDown();
        for (Future<Boolean> f : futures) {
            assertTrue(f.get());
        }
        pool.shutdownNow();
    }

    @Test
    @DisplayName("Empty batch and invalid thread count")
    void trivial() {
        try (BatchPricer batch = new BatchPricer(new BondPricer(), 1)) {
            assertTrue(batch.priceAll(List.of()).isEmpty());
        }
        boolean threw = false;
        try {
            new BatchPricer(new BondPricer(), 0).close();
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        assertTrue(threw);
        assertFalse(new BatchPricer.Outcome(0, "x", null, "e").success());
    }

    private static PricingResult safePrice(BondPricer p, BatchPricer.Request r) {
        try {
            return p.price(r.bond(), r.settlement(), r.quote(), r.curve(), false);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
