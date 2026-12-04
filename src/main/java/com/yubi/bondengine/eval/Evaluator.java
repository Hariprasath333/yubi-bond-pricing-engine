package com.yubi.bondengine.eval;

import com.yubi.bondengine.batch.BatchPricer;
import com.yubi.bondengine.core.calendar.BusinessCalendar;
import com.yubi.bondengine.core.pricing.BondPricer;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import com.yubi.bondengine.core.pricing.ZeroCurve;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * End-to-end evaluation run (the default container command):
 * 1. prices the sample (or any supplied) bond file and writes results.csv,
 * 2. stress-tests the engine on N seeded random bonds and checks invariants out of sample,
 * 3. benchmarks latency percentiles and parallel throughput, writing benchmark.json.
 *
 * <p>Usage: evaluate [--bonds F] [--curve F] [--holidays F] [--out DIR] [--n N] [--threads T] [--seed S]
 */
public final class Evaluator {

    private final PrintStream out;

    public Evaluator(PrintStream out) {
        this.out = out;
    }

    public static void main(String[] args) throws IOException {
        int code = new Evaluator(System.out).run(args);
        if (code != 0) {
            System.exit(code);
        }
    }

    public int run(String[] args) throws IOException {
        Args a = Args.parse(args);
        Files.createDirectories(a.outDir);
        ZeroCurve curve = Files.exists(a.curve) ? CsvLoader.loadCurve(a.curve) : null;
        BusinessCalendar holidays = Files.exists(a.holidays)
                ? BusinessCalendar.withHolidays("HOLIDAYS", CsvLoader.loadHolidays(a.holidays))
                : BusinessCalendar.WEEKENDS_ONLY;

        BondPricer pricer = new BondPricer();
        int failures = 0;
        try (BatchPricer batch = new BatchPricer(pricer, a.threads)) {
            out.println("=== Yubi Bond Pricing Engine :: evaluation ===");
            out.printf(Locale.ROOT, "bonds=%s curve=%s threads=%d%n", a.bonds, curve == null ? "none" : a.curve, a.threads);
            failures += priceFile(a, curve, holidays, batch);
            failures += stress(a, curve, pricer, batch);
        }
        out.println(failures == 0 ? "RESULT: PASS" : "RESULT: FAIL (" + failures + " invariant violations)");
        return failures == 0 ? 0 : 2;
    }

    private int priceFile(Args a, ZeroCurve curve, BusinessCalendar holidays, BatchPricer batch) throws IOException {
        if (!Files.exists(a.bonds)) {
            out.println("no bond file at " + a.bonds + ", skipping file pricing");
            return 0;
        }
        List<CsvLoader.Row> rows = CsvLoader.loadBonds(a.bonds, curve, holidays);
        List<BatchPricer.Request> reqs = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        lines.add("id,status,quote_type,clean_price,dirty_price,accrued,ytm,macaulay_duration,modified_duration,"
                + "convexity,dv01,elasticity,z_spread_bp,effective_duration,next_coupon,ex_coupon,error");
        for (CsvLoader.Row r : rows) {
            if (r.request() == null) {
                lines.add("line-" + r.line() + ",INVALID,,,,,,,,,,,,,,," + csvSafe(r.error()));
            } else {
                reqs.add(r.request());
            }
        }
        List<BatchPricer.Outcome> outcomes = batch.priceAll(reqs);
        out.println();
        out.printf(Locale.ROOT, "%-22s %-11s %10s %10s %8s %8s %7s %8s %8s%n",
                "id", "quote", "clean", "dirty", "accrued", "ytm%", "modDur", "convex", "zSprBp");
        for (BatchPricer.Outcome o : outcomes) {
            if (!o.success()) {
                lines.add(o.bondId() + ",ERROR,,,,,,,,,,,,,,," + csvSafe(o.error()));
                out.printf(Locale.ROOT, "%-22s ERROR %s%n", o.bondId(), o.error());
                continue;
            }
            PricingResult p = o.result();
            lines.add(String.join(",", p.bondId(), "OK", p.quoteType().name(), f(p.cleanPrice()), f(p.dirtyPrice()),
                    f(p.accruedInterest()), f(p.yieldToMaturity()), f(p.macaulayDuration()), f(p.modifiedDuration()),
                    f(p.convexity()), f(p.dv01()), f(p.priceYieldElasticity()),
                    p.zSpreadBp() == null ? "" : f(p.zSpreadBp()),
                    p.effectiveDuration() == null ? "" : f(p.effectiveDuration()),
                    p.nextCouponDate().toString(), Boolean.toString(p.exCoupon()), ""));
            out.printf(Locale.ROOT, "%-22s %-11s %10.6f %10.6f %8.5f %8.4f %7.3f %8.2f %8s%n",
                    p.bondId(), p.quoteType(), p.cleanPrice(), p.dirtyPrice(), p.accruedInterest(),
                    p.yieldToMaturity() * 100, p.modifiedDuration(), p.convexity(),
                    p.zSpreadBp() == null ? "-" : String.format(Locale.ROOT, "%.2f", p.zSpreadBp()));
        }
        Path results = a.outDir.resolve("results.csv");
        Files.write(results, lines, StandardCharsets.UTF_8);
        long invalid = rows.stream().filter(r -> r.request() == null).count();
        long errors = outcomes.stream().filter(o -> !o.success()).count();
        out.printf(Locale.ROOT, "%npriced %d bonds (%d rejected at validation, %d pricing errors) -> %s%n",
                outcomes.size() - errors, invalid, errors, results);
        return 0; // invalid inputs are reported, they are not engine failures
    }

    private int stress(Args a, ZeroCurve curve, BondPricer pricer, BatchPricer batch) throws IOException {
        out.printf(Locale.ROOT, "%n=== stress + benchmark: %d random bonds, seed %d ===%n", a.n, a.seed);
        List<BatchPricer.Request> generated = SyntheticBonds.requests(a.seed, a.n, curve);
        int violations = 0;
        // Random settlement dates can legitimately be invalid (e.g. after an adjusted redemption date):
        // those must be rejected with IllegalArgumentException. Any other exception on a valid bond is a defect.
        List<BatchPricer.Request> reqs = new ArrayList<>(generated.size());
        int rejected = 0;
        int engineErrors = 0;
        for (BatchPricer.Request r : generated) {
            try {
                pricer.price(r.bond(), r.settlement(), r.quote(), r.curve(), false);
                reqs.add(r);
            } catch (IllegalArgumentException e) {
                rejected++;
            } catch (RuntimeException e) {
                engineErrors++;
                out.println("engine error on " + r.bond().id() + ": " + e);
            }
        }
        violations += engineErrors;
        out.printf(Locale.ROOT, "generated=%d priced=%d rejected-invalid-input=%d engine-errors=%d%n",
                generated.size(), reqs.size(), rejected, engineErrors);
        if (reqs.isEmpty()) {
            return violations + 1;
        }

        // Warm up the JIT so latency numbers reflect steady state.
        batch.priceSequential(reqs.subList(0, Math.min(reqs.size(), 20_000)));

        // 1. Single-thread latency: yield -> price (+ risk, + z-spread when a curve is present).
        long[] lat = new long[reqs.size()];
        List<PricingResult> fwd = new ArrayList<>(reqs.size());
        for (int i = 0; i < reqs.size(); i++) {
            BatchPricer.Request r = reqs.get(i);
            long t0 = System.nanoTime();
            PricingResult res = pricer.price(r.bond(), r.settlement(), r.quote(), r.curve(), false);
            lat[i] = System.nanoTime() - t0;
            fwd.add(res);
        }

        // 2. Price -> yield round trip on the same bonds (the solver path), checking the invariant.
        long[] latInv = new long[reqs.size()];
        double maxYieldErr = 0;
        int nonMonotone = 0;
        for (int i = 0; i < reqs.size(); i++) {
            BatchPricer.Request r = reqs.get(i);
            PricingResult p = fwd.get(i);
            long t0 = System.nanoTime();
            PricingResult back = pricer.price(r.bond(), r.settlement(), Quote.cleanPrice(p.cleanPrice()), null, false);
            latInv[i] = System.nanoTime() - t0;
            maxYieldErr = Math.max(maxYieldErr, Math.abs(back.yieldToMaturity() - r.quote().value()));
            double up = pricer.price(r.bond(), r.settlement(), Quote.yield(r.quote().value() + 1e-4)).dirtyPrice();
            if (!(up < p.dirtyPrice())) {
                nonMonotone++;
            }
        }
        if (maxYieldErr > 1e-9) {
            violations++;
        }
        violations += nonMonotone;

        // 3. Throughput: sequential vs parallel, and bitwise determinism between them.
        long s0 = System.nanoTime();
        List<BatchPricer.Outcome> seq = batch.priceSequential(reqs);
        long seqNs = System.nanoTime() - s0;
        long p0 = System.nanoTime();
        List<BatchPricer.Outcome> par = batch.priceAll(reqs);
        long parNs = System.nanoTime() - p0;
        int mismatches = 0;
        for (int i = 0; i < seq.size(); i++) {
            if (!seq.get(i).result().equals(par.get(i).result())) {
                mismatches++;
            }
        }
        violations += mismatches;

        Arrays.sort(lat);
        Arrays.sort(latInv);
        double seqTput = reqs.size() / (seqNs / 1e9);
        double parTput = reqs.size() / (parNs / 1e9);
        out.printf(Locale.ROOT, "latency yield->price+risk  (us): p50=%.2f p90=%.2f p99=%.2f p99.9=%.2f max=%.2f%n",
                us(pct(lat, 50)), us(pct(lat, 90)), us(pct(lat, 99)), us(pct(lat, 99.9)), us(lat[lat.length - 1]));
        out.printf(Locale.ROOT, "latency price->yield solve (us): p50=%.2f p90=%.2f p99=%.2f p99.9=%.2f max=%.2f%n",
                us(pct(latInv, 50)), us(pct(latInv, 90)), us(pct(latInv, 99)), us(pct(latInv, 99.9)), us(latInv[latInv.length - 1]));
        out.printf(Locale.ROOT, "throughput: sequential=%.0f/s parallel(%d threads)=%.0f/s speedup=%.2fx%n",
                seqTput, batch.threads(), parTput, parTput / seqTput);
        out.printf(Locale.ROOT, "invariant price->yield round trip: max |dy| = %.3e (limit 1e-9) %s%n",
                maxYieldErr, maxYieldErr <= 1e-9 ? "OK" : "FAIL");
        out.printf(Locale.ROOT, "invariant price strictly decreasing in yield: %d violations %s%n",
                nonMonotone, nonMonotone == 0 ? "OK" : "FAIL");
        out.printf(Locale.ROOT, "invariant parallel == sequential (bitwise): %d mismatches %s%n",
                mismatches, mismatches == 0 ? "OK" : "FAIL");

        String json = String.format(Locale.ROOT, """
                {
                  "bonds": %d, "seed": %d, "threads": %d, "availableProcessors": %d, "java": "%s",
                  "latencyPriceUs": {"p50": %.3f, "p90": %.3f, "p99": %.3f, "p999": %.3f},
                  "latencySolveUs": {"p50": %.3f, "p90": %.3f, "p99": %.3f, "p999": %.3f},
                  "throughputSequentialPerSec": %.0f, "throughputParallelPerSec": %.0f, "speedup": %.3f,
                  "maxRoundTripYieldError": %.3e, "monotonicityViolations": %d, "determinismMismatches": %d
                }
                """, reqs.size(), a.seed, batch.threads(), Runtime.getRuntime().availableProcessors(),
                System.getProperty("java.version"),
                us(pct(lat, 50)), us(pct(lat, 90)), us(pct(lat, 99)), us(pct(lat, 99.9)),
                us(pct(latInv, 50)), us(pct(latInv, 90)), us(pct(latInv, 99)), us(pct(latInv, 99.9)),
                seqTput, parTput, parTput / seqTput, maxYieldErr, nonMonotone, mismatches);
        Files.writeString(a.outDir.resolve("benchmark.json"), json, StandardCharsets.UTF_8);
        return violations;
    }

    private static long pct(long[] sorted, double p) {
        int i = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, i))];
    }

    private static double us(long ns) {
        return ns / 1_000.0;
    }

    private static String f(double x) {
        return String.format(Locale.ROOT, "%.10f", x);
    }

    private static String csvSafe(String s) {
        return s == null ? "" : s.replace(',', ';').replace('\n', ' ');
    }

    record Args(Path bonds, Path curve, Path holidays, Path outDir, int n, int threads, long seed) {
        static Args parse(String[] args) {
            Path bonds = Path.of("sample/bonds.csv");
            Path curve = Path.of("sample/curve.csv");
            Path holidays = Path.of("sample/holidays.csv");
            Path outDir = Path.of("out");
            int n = 100_000;
            int threads = Runtime.getRuntime().availableProcessors();
            long seed = 20261206L;
            for (int i = 0; i < args.length; i++) {
                String k = args[i];
                if (k.equals("evaluate")) {
                    continue;
                }
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("missing value for " + k);
                }
                String v = args[++i];
                switch (k) {
                    case "--bonds" -> bonds = Path.of(v);
                    case "--curve" -> curve = Path.of(v);
                    case "--holidays" -> holidays = Path.of(v);
                    case "--out" -> outDir = Path.of(v);
                    case "--n" -> n = Integer.parseInt(v);
                    case "--threads" -> threads = Integer.parseInt(v);
                    case "--seed" -> seed = Long.parseLong(v);
                    default -> throw new IllegalArgumentException("unknown option " + k);
                }
            }
            if (n < 1) {
                throw new IllegalArgumentException("--n must be >= 1");
            }
            return new Args(bonds, curve, holidays, outDir, n, Math.max(1, threads), seed);
        }
    }
}
