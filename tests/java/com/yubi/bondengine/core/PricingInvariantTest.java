package com.yubi.bondengine.core;

import com.yubi.bondengine.TestBonds;
import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.Frequency;
import com.yubi.bondengine.core.pricing.BondPricer;
import com.yubi.bondengine.core.pricing.CashFlow;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import com.yubi.bondengine.eval.SyntheticBonds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Property-based invariant tests. Each test draws thousands of random bonds from a fixed seed
 * (reproducible) across every convention, so nothing here is tuned to a hand-picked example.
 */
class PricingInvariantTest {

    private static final int CASES = 4_000;
    private final BondPricer pricer = new BondPricer();

    private interface Case {
        void check(Bond bond, LocalDate settle, double y, PricingResult r);
    }

    private void forAll(long seed, Case c) {
        SplittableRandom rnd = new SplittableRandom(seed);
        int checked = 0;
        while (checked < CASES) {
            Bond b = SyntheticBonds.randomBond(rnd, "P" + checked);
            LocalDate settle = SyntheticBonds.randomSettlement(rnd, b);
            double y = rnd.nextDouble(-0.005, 0.20);
            PricingResult r;
            try {
                r = pricer.price(b, settle, Quote.yield(y), null, true);
            } catch (IllegalArgumentException invalidSettlement) {
                continue; // e.g. settlement after the adjusted redemption date: correctly rejected
            }
            c.check(b, settle, y, r);
            checked++;
        }
    }

    @Test
    @DisplayName("Round trip: yield -> clean price -> yield recovers the yield to 1e-9")
    void roundTrip() {
        forAll(1, (b, s, y, r) -> {
            PricingResult back = pricer.price(b, s, Quote.cleanPrice(r.cleanPrice()));
            assertEquals(y, back.yieldToMaturity(), 1e-9, b.id());
            PricingResult backDirty = pricer.price(b, s, Quote.dirtyPrice(r.dirtyPrice()));
            assertEquals(y, backDirty.yieldToMaturity(), 1e-9, b.id());
        });
    }

    @Test
    @DisplayName("Price is strictly decreasing and convex in yield")
    void monotoneConvex() {
        forAll(2, (b, s, y, r) -> {
            double h = 1e-3;
            double up = pricer.price(b, s, Quote.yield(y + h)).dirtyPrice();
            double down = pricer.price(b, s, Quote.yield(y - h)).dirtyPrice();
            assertTrue(up < r.dirtyPrice() && r.dirtyPrice() < down, b.id());
            assertTrue(up + down - 2 * r.dirtyPrice() > -1e-9, "convexity " + b.id());
            assertTrue(r.convexity() > 0, b.id());
        });
    }

    @Test
    @DisplayName("Dirty = clean + accrued; accrued bounded by the current coupon")
    void dirtyCleanAccrued() {
        forAll(3, (b, s, y, r) -> {
            assertEquals(r.dirtyPrice(), r.cleanPrice() + r.accruedInterest(), 1e-9, b.id());
            if (!r.exCoupon()) {
                assertTrue(r.accruedInterest() >= 0, b.id());
            } else {
                assertTrue(r.accruedInterest() <= 0, b.id());
            }
            double pv = r.cashFlows().stream().mapToDouble(CashFlow::presentValue).sum();
            assertEquals(r.dirtyAmount(), pv, Math.abs(r.dirtyAmount()) * 1e-11, b.id());
        });
    }

    @Test
    @DisplayName("Analytic modified duration, convexity and DV01 match central finite differences")
    void analyticRiskMatchesFiniteDifference() {
        forAll(4, (b, s, y, r) -> {
            double h = 1e-5;
            double up = pricer.price(b, s, Quote.yield(y + h)).dirtyPrice();
            double down = pricer.price(b, s, Quote.yield(y - h)).dirtyPrice();
            double p = r.dirtyPrice();
            double fdDur = (down - up) / (2 * h * p);
            double fdConv = (up + down - 2 * p) / (h * h * p);
            assertEquals(fdDur, r.modifiedDuration(), 1e-5 * Math.max(1, r.modifiedDuration()), b.id());
            assertEquals(fdConv, r.convexity(), 1e-3 * Math.max(1, r.convexity()), b.id());
            assertEquals((down - up) / 2 / (h * 1e4), r.dv01(), 1e-6 * Math.max(1, r.dv01()), b.id());
            assertEquals(-r.modifiedDuration() * y, r.priceYieldElasticity(), 1e-15, b.id());
        });
    }

    @Test
    @DisplayName("At a coupon date, a regular bullet priced at its coupon rate is exactly par")
    void parAtCouponDate() {
        SplittableRandom rnd = new SplittableRandom(5);
        for (int i = 0; i < 2_000; i++) {
            Frequency f = Frequency.values()[rnd.nextInt(Frequency.values().length)];
            DayCount dc = rnd.nextBoolean() ? DayCount.ACT_ACT_ICMA : DayCount.THIRTY_360_US;
            double c = Math.round(rnd.nextDouble(0.001, 0.15) * 1e4) / 1e4;
            // Day 1..27 only: under 30/360 US a period starting on the last day of February counts 28 days,
            // so a bond dated the 28th is legitimately *not* at par (the convention, not an engine error).
            LocalDate issue = LocalDate.of(2015, 1 + rnd.nextInt(12), 1 + rnd.nextInt(27));
            int years = 1 + rnd.nextInt(30);
            Bond b = TestBonds.bullet("PAR" + i, c).issue(issue).maturity(issue.plusYears(years))
                    .frequency(f).dayCount(dc).build();
            LocalDate settle = issue.plusMonths((long) f.months() * rnd.nextInt(years * f.perYear()));
            PricingResult r = pricer.price(b, settle, Quote.yield(c));
            assertEquals(100.0, r.cleanPrice(), 1e-10, b.id() + " " + settle);
            assertEquals(0.0, r.accruedInterest(), 0.0);
        }
    }

    @Test
    @DisplayName("Zero coupon: Macaulay duration equals time to maturity in coupon periods / f")
    void zeroCouponDuration() {
        SplittableRandom rnd = new SplittableRandom(6);
        for (int i = 0; i < 2_000; i++) {
            Bond b = TestBonds.bullet("Z" + i, 0.0).maturity(LocalDate.of(2020, 1, 15).plusMonths(6 + rnd.nextInt(360))).build();
            LocalDate settle = LocalDate.of(2020, 1, 15).plusDays(rnd.nextInt(170));
            PricingResult r = pricer.price(b, settle, Quote.yield(rnd.nextDouble(0.0, 0.12)), null, true);
            CashFlow redemption = r.cashFlows().get(r.cashFlows().size() - 1);
            assertEquals(redemption.periods() / 2.0, r.macaulayDuration(), 1e-12, b.id());
        }
    }

    @Test
    @DisplayName("Higher coupon -> higher price; longer maturity -> higher duration (comparative statics)")
    void comparativeStatics() {
        LocalDate s = LocalDate.of(2024, 3, 1);
        double low = pricer.price(TestBonds.bullet("L", 0.05).build(), s, Quote.yield(0.07)).cleanPrice();
        double high = pricer.price(TestBonds.bullet("H", 0.09).build(), s, Quote.yield(0.07)).cleanPrice();
        assertTrue(high > low);
        double shortDur = pricer.price(TestBonds.bullet("S", 0.07).maturity(LocalDate.of(2027, 1, 15)).build(), s,
                Quote.yield(0.07)).modifiedDuration();
        double longDur = pricer.price(TestBonds.bullet("G", 0.07).build(), s, Quote.yield(0.07)).modifiedDuration();
        assertTrue(longDur > shortDur);
    }
}
