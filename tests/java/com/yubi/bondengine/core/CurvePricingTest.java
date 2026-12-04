package com.yubi.bondengine.core;

import com.yubi.bondengine.TestBonds;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.pricing.BondPricer;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import com.yubi.bondengine.core.pricing.ZeroCurve;
import com.yubi.bondengine.eval.SyntheticBonds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CurvePricingTest {

    private static final ZeroCurve CURVE = new ZeroCurve(
            new double[]{0.25, 0.5, 1, 2, 5, 10, 30},
            new double[]{0.056, 0.0575, 0.059, 0.061, 0.0645, 0.0672, 0.0715});
    private final BondPricer pricer = new BondPricer();

    @Test
    @DisplayName("Curve interpolation hits pillars exactly, is flat outside and continuous inside")
    void interpolation() {
        assertEquals(0.061, CURVE.zeroRate(2), 0.0);
        assertEquals(0.056, CURVE.zeroRate(0.01), 0.0);
        assertEquals(0.0715, CURVE.zeroRate(50), 0.0);
        assertEquals(CURVE.zeroRate(3 - 1e-12), CURVE.zeroRate(3 + 1e-12), 1e-12);
        assertEquals(1.0, CURVE.discountFactor(0), 0.0);
        for (double t = 0.1; t < 40; t += 0.1) {
            assertTrue(CURVE.discountFactor(t + 0.1) < CURVE.discountFactor(t), "DF must decrease");
        }
    }

    @Test
    @DisplayName("Invalid curves are rejected")
    void invalidCurves() {
        assertThrows(IllegalArgumentException.class, () -> new ZeroCurve(new double[]{1, 1}, new double[]{0.05, 0.05}));
        assertThrows(IllegalArgumentException.class, () -> new ZeroCurve(new double[]{2, 1}, new double[]{0.05, 0.05}));
        assertThrows(IllegalArgumentException.class, () -> new ZeroCurve(new double[]{0, 1}, new double[]{0.05, 0.05}));
        assertThrows(IllegalArgumentException.class, () -> new ZeroCurve(new double[]{1}, new double[]{Double.NaN}));
        assertThrows(IllegalArgumentException.class, () -> new ZeroCurve(new double[]{}, new double[]{}));
    }

    @Test
    @DisplayName("Z-spread round trip: price at spread s, re-solve the spread from that price")
    void zSpreadRoundTrip() {
        SplittableRandom rnd = new SplittableRandom(21);
        int n = 0;
        while (n < 2_000) {
            Bond b = SyntheticBonds.randomBond(rnd, "Z" + n);
            LocalDate s = SyntheticBonds.randomSettlement(rnd, b);
            double bp = rnd.nextDouble(-200, 1500);
            PricingResult atSpread;
            try {
                atSpread = pricer.price(b, s, Quote.zSpreadBp(bp), CURVE, false);
            } catch (IllegalArgumentException e) {
                continue;
            }
            PricingResult fromPrice = pricer.price(b, s, Quote.dirtyPrice(atSpread.dirtyPrice()), CURVE, false);
            assertEquals(bp, fromPrice.zSpreadBp(), 1e-6, b.id());
            assertTrue(fromPrice.effectiveDuration() > 0, b.id());
            n++;
        }
    }

    @Test
    @DisplayName("Flat curve, zero spread: effective duration is close to modified duration")
    void flatCurveDuration() {
        ZeroCurve flat = new ZeroCurve(new double[]{1}, new double[]{0.07});
        Bond b = TestBonds.bullet("FLAT", 0.07).build();
        PricingResult r = pricer.price(b, LocalDate.of(2024, 3, 1), Quote.zSpreadBp(0), flat, false);
        assertEquals(r.modifiedDuration(), r.effectiveDuration(), 0.25);
        assertEquals(0.0, r.zSpreadBp(), 0.0);
    }
}
