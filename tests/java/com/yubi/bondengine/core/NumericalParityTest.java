package com.yubi.bondengine.core;

import com.yubi.bondengine.TestBonds;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.Frequency;
import com.yubi.bondengine.core.pricing.BondPricer;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Precision audit: the engine works in IEEE-754 doubles for speed. Here it is compared against an
 * independent 34-significant-digit BigDecimal (DECIMAL128) reference. When settlement is on a coupon date
 * all exponents are integers, so the reference is exact to 34 digits and isolates the engine's
 * floating-point error.
 */
class NumericalParityTest {

    private static final MathContext MC = MathContext.DECIMAL128;

    @Test
    @DisplayName("double engine vs DECIMAL128 reference: |error| < 1e-11 per 100 face on 3,000 bonds")
    void decimalReference() {
        BondPricer pricer = new BondPricer();
        SplittableRandom rnd = new SplittableRandom(11);
        double worst = 0;
        for (int i = 0; i < 3_000; i++) {
            Frequency f = Frequency.values()[rnd.nextInt(Frequency.values().length)];
            int years = 1 + rnd.nextInt(30);
            int periodsLeft = 1 + rnd.nextInt(years * f.perYear());
            String coupon = String.format(java.util.Locale.ROOT, "%.4f", rnd.nextDouble(0.0, 0.15));
            String yield = String.format(java.util.Locale.ROOT, "%.4f", rnd.nextDouble(-0.005, 0.20));
            LocalDate issue = LocalDate.of(2010, 1, 15);
            LocalDate maturity = issue.plusYears(years);
            LocalDate settle = maturity.minusMonths((long) periodsLeft * f.months());
            Bond b = TestBonds.bullet("D" + i, Double.parseDouble(coupon)).issue(issue).maturity(maturity)
                    .frequency(f).build();
            PricingResult r = pricer.price(b, settle, Quote.yield(Double.parseDouble(yield)));

            BigDecimal c = new BigDecimal(coupon).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(f.perYear()), MC);
            BigDecimal v = BigDecimal.ONE.add(new BigDecimal(yield).divide(BigDecimal.valueOf(f.perYear()), MC), MC);
            BigDecimal pv = BigDecimal.ZERO;
            for (int k = 1; k <= periodsLeft; k++) {
                BigDecimal cf = k == periodsLeft ? c.add(BigDecimal.valueOf(100)) : c;
                pv = pv.add(cf.divide(v.pow(k, MC), MC), MC);
            }
            double err = Math.abs(pv.doubleValue() - r.dirtyPrice());
            worst = Math.max(worst, err);
            assertEquals(pv.doubleValue(), r.dirtyPrice(), 1e-11, b.id());
        }
        assertTrue(worst < 1e-11, "worst error " + worst);
    }

    @Test
    @DisplayName("Determinism: repeated pricing is bit-identical (StrictMath, no hidden state)")
    void bitIdentical() {
        BondPricer a = new BondPricer();
        BondPricer b = new BondPricer();
        Bond bond = TestBonds.bullet("DET", 0.0713).build();
        LocalDate s = LocalDate.of(2023, 7, 3);
        PricingResult r1 = a.price(bond, s, Quote.cleanPrice(97.3125));
        for (int i = 0; i < 1_000; i++) {
            PricingResult r2 = b.price(bond, s, Quote.cleanPrice(97.3125));
            assertEquals(Double.doubleToRawLongBits(r1.yieldToMaturity()), Double.doubleToRawLongBits(r2.yieldToMaturity()));
            assertEquals(r1, r2);
        }
    }
}
