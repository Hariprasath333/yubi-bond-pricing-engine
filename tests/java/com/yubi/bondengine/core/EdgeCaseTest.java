package com.yubi.bondengine.core;

import com.yubi.bondengine.TestBonds;
import com.yubi.bondengine.core.calendar.BusinessCalendar;
import com.yubi.bondengine.core.calendar.BusinessDayConvention;
import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.Frequency;
import com.yubi.bondengine.core.instrument.StubType;
import com.yubi.bondengine.core.instrument.YieldConvention;
import com.yubi.bondengine.core.pricing.BondPricer;
import com.yubi.bondengine.core.pricing.PricingException;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EdgeCaseTest {

    private final BondPricer pricer = new BondPricer();
    private final Bond bond = TestBonds.bullet("E", 0.07).build();

    @Test
    @DisplayName("Settlement before issue, at maturity or after maturity is rejected")
    void settlementOutsideLife() {
        assertThrows(IllegalArgumentException.class, () -> pricer.price(bond, LocalDate.of(2019, 12, 31), Quote.yield(0.07)));
        assertThrows(IllegalArgumentException.class, () -> pricer.price(bond, LocalDate.of(2030, 1, 15), Quote.yield(0.07)));
        assertThrows(IllegalArgumentException.class, () -> pricer.price(bond, LocalDate.of(2031, 1, 1), Quote.yield(0.07)));
        // the day before maturity is fine
        assertTrue(pricer.price(bond, LocalDate.of(2030, 1, 14), Quote.yield(0.07)).dirtyPrice() > 100);
    }

    @Test
    @DisplayName("Invalid term sheets are rejected at construction")
    void invalidTerms() {
        assertThrows(IllegalArgumentException.class, () -> TestBonds.bullet("X", -0.01).build());
        assertThrows(IllegalArgumentException.class, () -> TestBonds.bullet("X", 1.5).build());
        assertThrows(IllegalArgumentException.class, () -> TestBonds.bullet("X", Double.NaN).build());
        assertThrows(IllegalArgumentException.class, () -> TestBonds.bullet("X", 0.05).face(0).build());
        assertThrows(IllegalArgumentException.class,
                () -> TestBonds.bullet("X", 0.05).maturity(LocalDate.of(2020, 1, 15)).build());
        assertThrows(IllegalArgumentException.class, () -> TestBonds.bullet(" ", 0.05).build());
        assertThrows(IllegalArgumentException.class, () -> TestBonds.bullet("X", 0.05).exCouponDays(40).build());
    }

    @Test
    @DisplayName("Invalid quotes are rejected")
    void invalidQuotes() {
        LocalDate s = LocalDate.of(2024, 3, 1);
        assertThrows(IllegalArgumentException.class, () -> Quote.cleanPrice(0));
        assertThrows(IllegalArgumentException.class, () -> Quote.cleanPrice(-5));
        assertThrows(IllegalArgumentException.class, () -> Quote.yield(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> pricer.price(bond, s, Quote.yield(-2.0))); // <= -f
        assertThrows(IllegalArgumentException.class, () -> pricer.price(bond, s, Quote.zSpreadBp(50))); // no curve
    }

    @Test
    @DisplayName("Ex-coupon: negative accrued and the next coupon is excluded from the buyer's flows")
    void exCoupon() {
        Bond ex = TestBonds.bullet("EX", 0.04).exCouponDays(7).build();
        LocalDate cum = LocalDate.of(2026, 1, 7);  // 8 days before the 2026-01-15 coupon
        LocalDate exd = LocalDate.of(2026, 1, 8);  // 7 days before -> ex-coupon
        PricingResult rCum = pricer.price(ex, cum, Quote.yield(0.04), null, true);
        PricingResult rEx = pricer.price(ex, exd, Quote.yield(0.04), null, true);
        assertFalse(rCum.exCoupon());
        assertTrue(rEx.exCoupon());
        assertTrue(rEx.accruedInterest() < 0);
        assertEquals(0.0, rEx.cashFlows().get(0).coupon(), 0.0);
        assertEquals(2.0, rCum.cashFlows().get(0).coupon(), 1e-12);
        // Clean price is continuous across the ex date (only the split between clean and accrued changes).
        assertEquals(rCum.cleanPrice(), rEx.cleanPrice(), 0.01);
    }

    @Test
    @DisplayName("Payment rolled on/before settlement by PRECEDING belongs to the seller")
    void paymentRolledBeforeSettlement() {
        // Coupon date 2026-11-15 is a Sunday; PRECEDING pays Friday 2026-11-13.
        Bond b = TestBonds.bullet("ROLL", 0.06).issue(LocalDate.of(2021, 11, 15)).maturity(LocalDate.of(2031, 11, 15))
                .paymentConvention(BusinessDayConvention.PRECEDING).calendar(BusinessCalendar.WEEKENDS_ONLY).build();
        PricingResult r = pricer.price(b, LocalDate.of(2026, 11, 14), Quote.yield(0.06), null, true);
        assertTrue(r.exCoupon());
        assertEquals(0.0, r.cashFlows().get(0).total(), 0.0);
        // Same roll in the final period means the bond is already redeemed.
        Bond last = TestBonds.bullet("ROLL2", 0.06).issue(LocalDate.of(2021, 11, 15)).maturity(LocalDate.of(2026, 11, 15))
                .paymentConvention(BusinessDayConvention.PRECEDING).calendar(BusinessCalendar.WEEKENDS_ONLY).build();
        assertThrows(IllegalArgumentException.class, () -> pricer.price(last, LocalDate.of(2026, 11, 14), Quote.yield(0.06)));
    }

    @Test
    @DisplayName("Leap-year February 29 maturity with end-of-month rule")
    void leapYearEom() {
        Bond b = Bond.builder("LEAP").issue(LocalDate.of(2022, 2, 28)).maturity(LocalDate.of(2032, 2, 29)).coupon(0.035)
                .frequency(Frequency.ANNUAL).dayCount(DayCount.ACT_ACT_ICMA).endOfMonth(true).build();
        PricingResult r = pricer.price(b, LocalDate.of(2028, 2, 29), Quote.yield(0.035));
        assertEquals(100.0, r.cleanPrice(), 1e-10); // settlement exactly on a (leap-day) coupon date
    }

    @Test
    @DisplayName("Negative yields, very high yields and deep-discount prices all solve")
    void extremeYields() {
        LocalDate s = LocalDate.of(2024, 3, 1);
        assertTrue(pricer.price(bond, s, Quote.yield(-0.01)).cleanPrice() > 100);
        double p = pricer.price(bond, s, Quote.yield(5.0)).cleanPrice(); // 500%
        assertTrue(p > 0 && p < 20);
        assertEquals(5.0, pricer.price(bond, s, Quote.cleanPrice(p)).yieldToMaturity(), 1e-9);
        double deep = pricer.price(bond, s, Quote.cleanPrice(1.0)).yieldToMaturity();
        assertTrue(deep > 1.0);
        Bond zero = TestBonds.bullet("Z", 0.0).build();
        assertTrue(pricer.price(zero, s, Quote.cleanPrice(104)).yieldToMaturity() < 0);
    }

    @Test
    @DisplayName("Unattainable prices fail loudly instead of returning a wrong yield")
    void unattainablePrice() {
        // One day before maturity no admissible yield can make a 7% bond worth 10x par.
        assertThrows(PricingException.class,
                () -> pricer.price(bond, LocalDate.of(2030, 1, 14), Quote.cleanPrice(1000)));
    }

    @Test
    @DisplayName("Simple-interest final period: one period left uses P = CF / (1 + t*y/f)")
    void simpleFinalPeriod() {
        Bond b = TestBonds.excel("SF", LocalDate.of(2020, 1, 15), LocalDate.of(2030, 1, 15), 0.06, DayCount.ACT_ACT_ICMA).build();
        LocalDate s = LocalDate.of(2029, 10, 15);
        PricingResult r = pricer.price(b, s, Quote.yield(0.05), null, true);
        double t = r.cashFlows().get(0).periods();
        assertEquals(103.0 / (1 + t * 0.05 / 2), r.dirtyAmount(), 1e-12);
        assertEquals(t / 2, r.macaulayDuration(), 1e-15);
    }

    @Test
    @DisplayName("Long final stub stays compounded (regression: simple formula broke the solver bracket)")
    void longFinalStubRegression() {
        Bond b = Bond.builder("SYN-728").issue(LocalDate.of(2015, 11, 12)).maturity(LocalDate.of(2017, 10, 20))
                .coupon(0.0864).frequency(Frequency.ANNUAL).dayCount(DayCount.ACT_365F)
                .paymentConvention(BusinessDayConvention.MODIFIED_PRECEDING).calendar(BusinessCalendar.WEEKENDS_ONLY)
                .endOfMonth(false).stub(StubType.LONG_FIRST).yieldConvention(YieldConvention.SIMPLE_IN_FINAL_PERIOD).build();
        LocalDate s = LocalDate.of(2016, 4, 15);
        PricingResult r = pricer.price(b, s, Quote.yield(-6.0E-4));
        assertEquals(-6.0E-4, pricer.price(b, s, Quote.cleanPrice(r.cleanPrice())).yieldToMaturity(), 1e-12);
    }

    @Test
    @DisplayName("Settlement on the issue date of a bond with a short first stub")
    void settleOnIssue() {
        Bond b = Bond.builder("ISS").issue(LocalDate.of(2026, 3, 10)).maturity(LocalDate.of(2031, 6, 30)).coupon(0.075)
                .dayCount(DayCount.ACT_ACT_ICMA).endOfMonth(true).build();
        PricingResult r = pricer.price(b, LocalDate.of(2026, 3, 10), Quote.yield(0.075));
        assertEquals(0.0, r.accruedInterest(), 0.0);
        assertTrue(Math.abs(r.cleanPrice() - 100) < 0.05); // close to par; not exact because of the stub
    }
}
