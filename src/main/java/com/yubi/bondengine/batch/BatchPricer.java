package com.yubi.bondengine.batch;

import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.pricing.BondPricer;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import com.yubi.bondengine.core.pricing.ZeroCurve;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Parallel batch pricer.
 *
 * <p>Concurrency model: the input is split into contiguous chunks; each worker writes only to its own
 * slice of a pre-sized result array, so there is no shared mutable state and no locking on the hot path.
 * {@link Future#get()} gives the happens-before edge that publishes the results to the caller.
 * Output order always equals input order, and one bad bond never fails the batch (error isolation).
 */
public final class BatchPricer implements AutoCloseable {

    public record Request(Bond bond, LocalDate settlement, Quote quote, ZeroCurve curve, boolean includeCashFlows) {
    }

    public record Outcome(int index, String bondId, PricingResult result, String error) {
        public boolean success() {
            return result != null;
        }
    }

    private final BondPricer pricer;
    private final ExecutorService pool;
    private final int threads;

    public BatchPricer(BondPricer pricer, int threads) {
        if (threads < 1) {
            throw new IllegalArgumentException("threads must be >= 1");
        }
        this.pricer = pricer;
        this.threads = threads;
        AtomicInteger n = new AtomicInteger();
        this.pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "bond-pricer-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    public List<Outcome> priceSequential(List<Request> requests) {
        Outcome[] out = new Outcome[requests.size()];
        priceRange(requests, out, 0, requests.size());
        return Arrays.asList(out);
    }

    public List<Outcome> priceAll(List<Request> requests) {
        int n = requests.size();
        Outcome[] out = new Outcome[n];
        if (n == 0) {
            return List.of();
        }
        int chunk = Math.max(64, (n + threads * 4 - 1) / (threads * 4)); // ~4 chunks/thread for load balance
        List<Future<?>> futures = new ArrayList<>();
        for (int start = 0; start < n; start += chunk) {
            int from = start;
            int to = Math.min(n, start + chunk);
            futures.add(pool.submit(() -> priceRange(requests, out, from, to)));
        }
        for (Future<?> f : futures) {
            try {
                f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("batch interrupted", e);
            } catch (ExecutionException e) {
                throw new IllegalStateException("batch worker failed", e.getCause());
            }
        }
        return Arrays.asList(out);
    }

    private void priceRange(List<Request> requests, Outcome[] out, int from, int to) {
        for (int i = from; i < to; i++) {
            Request r = requests.get(i);
            String id = r.bond() == null ? null : r.bond().id();
            try {
                PricingResult res = pricer.price(r.bond(), r.settlement(), r.quote(), r.curve(), r.includeCashFlows());
                out[i] = new Outcome(i, id, res, null);
            } catch (RuntimeException e) {
                out[i] = new Outcome(i, id, null, e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
    }

    public int threads() {
        return threads;
    }

    @Override
    public void close() {
        pool.shutdownNow();
    }
}
