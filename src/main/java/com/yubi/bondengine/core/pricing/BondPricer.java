package com.yubi.bondengine.core.pricing;

import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.YieldConvention;
import com.yubi.bondengine.core.schedule.CouponGrid;
import com.yubi.bondengine.core.schedule.CouponPeriod;
import com.yubi.bondengine.core.schedule.Schedule;
import com.yubi.bondengine.core.schedule.ScheduleGenerator;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stateless, thread-safe bond pricer.
 *
 * <p>Model: dirty = sum_k CF_k * (1 + y/f)^(-t_k), where t_k is the number of coupon periods from
 * settlement to coupon date k measured on the bond's coupon grid (t_k = w + k for regular bonds,
 * w = DSC/E). Clean = dirty - accrued. With a zero curve: dirty = sum_k CF_k * DF(T_k) * exp(-z * T_k).
 *
 * <p>Determinism: all transcendental math goes through {@link StrictMath}, so results are
 * bit-identical on every JVM, OS and CPU (Math.pow may use platform intrinsics that differ by an ulp).
 */
public final class BondPricer {

    private static final int DEFAULT_CACHE_LIMIT = 200_000;

    private final ConcurrentHashMap<Bond, Schedule> scheduleCache = new ConcurrentHashMap<>();
    private final int cacheLimit;

    public BondPricer() {
        this(DEFAULT_CACHE_LIMIT);
    }

    public BondPricer(int cacheLimit) {
        this.cacheLimit = cacheLimit;
    }

    /** Schedules depend only on the term sheet, so they are generated once and shared (immutable). */
    public Schedule schedule(Bond bond) {
        Schedule cached = scheduleCache.get(bond);
        if (cached != null) {
            return cached;
        }
        Schedule fresh = ScheduleGenerator.generate(bond);
        if (scheduleCache.size() < cacheLimit) {
            Schedule raced = scheduleCache.putIfAbsent(bond, fresh);
            return raced != null ? raced : fresh;
        }
        return fresh;
    }

    public PricingResult price(Bond bond, LocalDate settlement, Quote quote) {
        return price(bond, settlement, quote, null, false);
    }

    public PricingResult price(Bond bond, LocalDate settlement, Quote quote, ZeroCurve curve, boolean includeCashFlows) {
        if (settlement == null || quote == null) {
            throw new IllegalArgumentException("settlement and quote are required");
        }
        Schedule schedule = schedule(bond);
        Flows flows = Flows.of(schedule, settlement);
        int f = bond.frequency().perYear();
        // Simple interest applies only inside the final regular coupon period (t <= 1), per SIFMA/Excel.
        // A long final stub (t > 1) stays compounded: the simple formula's domain y > -f/t would otherwise
        // break the solver's bracket (found by the randomized stress test, see SUBMISSION.md section 8).
        boolean simpleLast = bond.yieldConvention() == YieldConvention.SIMPLE_IN_FINAL_PERIOD
                && flows.size() == 1 && flows.periods[0] <= 1.0;

        double dirtyAmount;
        double y;
        Double zSpread = null;
        switch (quote.type()) {
            case YIELD -> {
                y = quote.value();
                if (!(y > -f)) {
                    throw new IllegalArgumentException("yield must be > -" + f + " for frequency " + f);
                }
                dirtyAmount = flows.yieldValue(y, f, simpleLast)[0];
            }
            case CLEAN_PRICE -> {
                dirtyAmount = quote.value() / 100.0 * flows.outstanding + flows.accrued;
                y = solveYield(flows, dirtyAmount, f, simpleLast, bond.couponRate());
            }
            case DIRTY_PRICE -> {
                dirtyAmount = quote.value() / 100.0 * flows.outstanding;
                y = solveYield(flows, dirtyAmount, f, simpleLast, bond.couponRate());
            }
            case Z_SPREAD -> {
                if (curve == null) {
                    throw new IllegalArgumentException("Z_SPREAD quote requires a zero curve");
                }
                double s = quote.value() / 10_000.0;
                dirtyAmount = flows.curveValue(flows.discountFactors(curve), s)[0];
                y = solveYield(flows, dirtyAmount, f, simpleLast, bond.couponRate());
                zSpread = quote.value();
            }
            default -> throw new IllegalStateException();
        }

        Double effDuration = null;
        if (curve != null) {
            double[] dfs = flows.discountFactors(curve); // spread-independent: computed once, not per iteration
            if (zSpread == null) {
                zSpread = solveZSpread(flows, dfs, dirtyAmount) * 10_000.0;
            }
            double s = zSpread / 10_000.0;
            double up = flows.curveValue(flows.discountFactors(curve.shifted(1e-4)), s)[0];
            double down = flows.curveValue(flows.discountFactors(curve.shifted(-1e-4)), s)[0];
            effDuration = (down - up) / (2 * dirtyAmount * 1e-4);
        }

        double[] v = flows.yieldValue(y, f, simpleLast);
        double p = v[0];
        double modDur = -v[1] / p;
        double convexity = v[2] / p;
        double macDur = macaulay(flows, y, f, simpleLast, p);
        double dirtyPct = dirtyAmount / flows.outstanding * 100.0;
        double accruedPct = flows.accrued / flows.outstanding * 100.0;

        List<CashFlow> cfs = includeCashFlows ? flows.toCashFlows(y, f, simpleLast) : List.of();
        return new PricingResult(bond.id(), settlement, quote.type(),
                dirtyPct - accruedPct, dirtyPct, accruedPct, flows.accruedDays, y,
                macDur, modDur, convexity, modDur * dirtyPct * 1e-4, -modDur * y,
                zSpread, effDuration, flows.outstanding, dirtyAmount, flows.exCoupon,
                flows.nextCouponDate, cfs);
    }

    private static double solveYield(Flows flows, double dirtyAmount, int f, boolean simpleLast, double guess) {
        return MonotoneSolver.solveDecreasing(
                y -> flows.yieldValue(y, f, simpleLast)[0],
                y -> flows.yieldValue(y, f, simpleLast)[1],
                dirtyAmount, guess, -f * (1 - 1e-9));
    }

    private static double solveZSpread(Flows flows, double[] dfs, double dirtyAmount) {
        return MonotoneSolver.solveDecreasing(
                s -> flows.curveValue(dfs, s)[0],
                s -> flows.curveValue(dfs, s)[1],
                dirtyAmount, 0.0, -1.0);
    }

    private static double macaulay(Flows flows, double y, int f, boolean simpleLast, double p) {
        if (simpleLast) {
            return flows.periods[0] / f;
        }
        double inv = 1.0 / (1.0 + y / f);
        double w = StrictMath.pow(inv, flows.periods[0]);
        double s1 = 0;
        for (int i = 0; i < flows.size(); i++) {
            s1 += flows.amounts[i] * flows.periods[i] * w;
            w *= inv;
        }
        return s1 / (f * p);
    }

    /** Remaining cash flows from a settlement date, in flat arrays for a tight pricing loop. */
    static final class Flows {
        final double[] amounts;
        final double[] principals;
        final double[] periods;      // coupon periods to the unadjusted coupon date (yield discounting)
        final double[] curveTimes;   // ACT/365F years to the adjusted payment date (curve discounting)
        final List<CouponPeriod> source;
        final double outstanding;
        final double accrued;
        final long accruedDays;
        final boolean exCoupon;
        final LocalDate nextCouponDate;
        final LocalDate settlement;

        private Flows(double[] amounts, double[] principals, double[] periods, double[] curveTimes, List<CouponPeriod> source,
                      double outstanding, double accrued, long accruedDays, boolean exCoupon,
                      LocalDate nextCouponDate, LocalDate settlement) {
            this.amounts = amounts;
            this.principals = principals;
            this.periods = periods;
            this.curveTimes = curveTimes;
            this.source = source;
            this.outstanding = outstanding;
            this.accrued = accrued;
            this.accruedDays = accruedDays;
            this.exCoupon = exCoupon;
            this.nextCouponDate = nextCouponDate;
            this.settlement = settlement;
        }

        static Flows of(Schedule schedule, LocalDate settlement) {
            Bond bond = schedule.bond();
            CouponGrid grid = schedule.grid();
            int idx = schedule.periodIndexContaining(settlement);
            List<CouponPeriod> all = schedule.periods();
            CouponPeriod current = all.get(idx);

            boolean exCoupon = bond.exCouponDays() > 0
                    && !settlement.isBefore(current.accrualEnd().minusDays(bond.exCouponDays()));
            // Edge case: a PRECEDING-type roll can move the payment on or before settlement while the accrual
            // period is still open. That cash was paid to the seller (holder of record), so the buyer trades
            // ex-coupon and must not receive it. In the final period that means the bond is already redeemed.
            boolean paidToSeller = !current.paymentDate().isAfter(settlement);
            if (paidToSeller) {
                if (idx == all.size() - 1) {
                    throw new IllegalArgumentException("bond " + bond.id() + " was redeemed on "
                            + current.paymentDate() + " (adjusted), on or before settlement " + settlement);
                }
                exCoupon = true;
            }
            double accrued = current.notional() * current.couponRate()
                    * grid.accrualFraction(current.accrualStart(), settlement);
            if (exCoupon) {
                accrued -= current.couponAmount(); // negative accrued: the seller keeps the next coupon
            }
            long accruedDays = bond.dayCount().days(current.accrualStart(), settlement);

            int n = all.size() - idx;
            double[] amounts = new double[n];
            double[] principals = new double[n];
            double[] periods = new double[n];
            double[] curveTimes = new double[n];
            // Only the first period can be irregular (backward generation), so later flows are exactly
            // one period apart: t_k = t_0 + k. This keeps the build O(n) instead of O(n^2).
            double t0 = grid.periods(settlement, current.accrualEnd());
            for (int i = 0; i < n; i++) {
                CouponPeriod p = all.get(idx + i);
                double coupon = (i == 0 && exCoupon) ? 0.0 : p.couponAmount();
                double principal = (i == 0 && paidToSeller) ? 0.0 : p.principalAmount();
                amounts[i] = coupon + principal;
                principals[i] = principal;
                periods[i] = t0 + i;
                long days = ChronoUnit.DAYS.between(settlement, p.paymentDate());
                curveTimes[i] = Math.max(0, days) / 365.0;
            }
            return new Flows(amounts, principals, periods, curveTimes, all.subList(idx, all.size()),
                    current.notional(), accrued, accruedDays, exCoupon, current.accrualEnd(), settlement);
        }

        int size() {
            return amounts.length;
        }

        /** Returns {P(y), dP/dy, d2P/dy2}. Discount factors are built by one pow and repeated multiplication. */
        double[] yieldValue(double y, int f, boolean simpleLast) {
            if (simpleLast) {
                double a = amounts[0];
                double tf = periods[0] / f;
                double den = 1.0 + tf * y;
                return new double[]{a / den, -a * tf / (den * den), 2 * a * tf * tf / (den * den * den)};
            }
            double v = 1.0 + y / f;
            double inv = 1.0 / v;
            double w = StrictMath.pow(inv, periods[0]);
            double s0 = 0;
            double s1 = 0;
            double s2 = 0;
            for (int i = 0; i < amounts.length; i++) {
                double t = periods[i];
                double aw = amounts[i] * w;
                s0 += aw;
                s1 += aw * t;
                s2 += aw * t * (t + 1);
                w *= inv;
            }
            return new double[]{s0, -s1 / (f * v), s2 / ((double) f * f * v * v)};
        }

        double[] discountFactors(ZeroCurve curve) {
            double[] dfs = new double[curveTimes.length];
            for (int i = 0; i < dfs.length; i++) {
                dfs[i] = curve.discountFactor(curveTimes[i]);
            }
            return dfs;
        }

        /** Returns {P(s), dP/ds} given curve discount factors and a flat continuously-compounded spread s. */
        double[] curveValue(double[] dfs, double s) {
            double pv = 0;
            double d = 0;
            for (int i = 0; i < amounts.length; i++) {
                double t = curveTimes[i];
                double x = amounts[i] * dfs[i] * StrictMath.exp(-s * t);
                pv += x;
                d -= x * t;
            }
            return new double[]{pv, d};
        }

        List<CashFlow> toCashFlows(double y, int f, boolean simpleLast) {
            List<CashFlow> out = new ArrayList<>(amounts.length);
            for (int i = 0; i < amounts.length; i++) {
                CouponPeriod p = source.get(i);
                double df = simpleLast
                        ? 1.0 / (1.0 + periods[i] / f * y)
                        : StrictMath.pow(1.0 + y / f, -periods[i]);
                double coupon = amounts[i] - principals[i];
                out.add(new CashFlow(p.accrualEnd(), p.paymentDate(), coupon, principals[i],
                        periods[i], amounts[i] * df));
            }
            return out;
        }
    }
}
