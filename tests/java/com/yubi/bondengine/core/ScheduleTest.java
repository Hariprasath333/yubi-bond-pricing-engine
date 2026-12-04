package com.yubi.bondengine.core;

import com.yubi.bondengine.TestBonds;
import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.instrument.Amortization;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.CouponStep;
import com.yubi.bondengine.core.instrument.Frequency;
import com.yubi.bondengine.core.instrument.StubType;
import com.yubi.bondengine.core.schedule.CouponPeriod;
import com.yubi.bondengine.core.schedule.Schedule;
import com.yubi.bondengine.core.schedule.ScheduleGenerator;
import com.yubi.bondengine.eval.SyntheticBonds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleTest {

    @Test
    @DisplayName("Regular bond: 20 semi-annual periods, each exactly 0.5 under ICMA, ending at maturity")
    void regular() {
        Schedule s = ScheduleGenerator.generate(TestBonds.bullet("B", 0.07).build());
        assertEquals(20, s.periods().size());
        assertEquals(LocalDate.of(2020, 1, 15), s.periods().get(0).accrualStart());
        assertEquals(LocalDate.of(2030, 1, 15), s.periods().get(19).accrualEnd());
        for (CouponPeriod p : s.periods()) {
            assertEquals(0.5, p.accrualFraction(), 0.0);
            assertEquals(3.5, p.couponAmount(), 1e-12);
        }
    }

    @Test
    @DisplayName("End-of-month dates are anchored to maturity and never drift (31 -> 28 -> 28 bug)")
    void eomNoDrift() {
        Bond b = Bond.builder("EOM").issue(LocalDate.of(2025, 8, 31)).maturity(LocalDate.of(2027, 8, 31))
                .coupon(0.06).frequency(Frequency.MONTHLY).endOfMonth(true).build();
        for (CouponPeriod p : ScheduleGenerator.generate(b).periods()) {
            LocalDate e = p.accrualEnd();
            assertEquals(e.lengthOfMonth(), e.getDayOfMonth(), "not month end: " + e);
        }
        Bond noEom = Bond.builder("NOEOM").issue(LocalDate.of(2025, 8, 31)).maturity(LocalDate.of(2027, 8, 31))
                .coupon(0.06).frequency(Frequency.MONTHLY).endOfMonth(false).build();
        List<CouponPeriod> ps = ScheduleGenerator.generate(noEom).periods();
        // Without EOM, March gets the 31st again (anchored), not the 28th inherited from February.
        assertTrue(ps.stream().anyMatch(p -> p.accrualEnd().equals(LocalDate.of(2026, 3, 31))));
        assertTrue(ps.stream().anyMatch(p -> p.accrualEnd().equals(LocalDate.of(2026, 2, 28))));
    }

    @Test
    @DisplayName("Short first stub vs long first stub")
    void stubs() {
        Bond.Builder base = Bond.builder("STUB").issue(LocalDate.of(2026, 3, 10)).maturity(LocalDate.of(2031, 6, 30))
                .coupon(0.075).dayCount(DayCount.ACT_ACT_ICMA).endOfMonth(true);
        Schedule shortS = ScheduleGenerator.generate(base.stub(StubType.SHORT_FIRST).build());
        Schedule longS = ScheduleGenerator.generate(base.stub(StubType.LONG_FIRST).build());
        assertEquals(LocalDate.of(2026, 6, 30), shortS.periods().get(0).accrualEnd());
        assertEquals(LocalDate.of(2026, 12, 31), longS.periods().get(0).accrualEnd());
        assertEquals(shortS.periods().size() - 1, longS.periods().size());
        // ICMA: short stub 2026-03-10 -> 06-30 is 112 of 181 days in the quasi period 2025-12-31 -> 2026-06-30
        assertEquals(0.5 * 112 / 181.0, shortS.periods().get(0).accrualFraction(), 1e-15);
        // Long stub = short part + one full regular period
        assertEquals(0.5 * 112 / 181.0 + 0.5, longS.periods().get(0).accrualFraction(), 1e-15);
        // Total coupons are identical: merging the stub moves cash, it does not create or destroy it.
        double sumShort = shortS.periods().stream().mapToDouble(CouponPeriod::couponAmount).sum();
        double sumLong = longS.periods().stream().mapToDouble(CouponPeriod::couponAmount).sum();
        assertEquals(sumShort, sumLong, 1e-12);
    }

    @Test
    @DisplayName("Amortizing bond: notional steps down and total principal equals face")
    void amortizing() {
        Bond b = Bond.builder("AM").issue(LocalDate.of(2026, 1, 15)).maturity(LocalDate.of(2028, 1, 15))
                .coupon(0.115).frequency(Frequency.MONTHLY).dayCount(DayCount.ACT_365F).endOfMonth(false)
                .amortization(List.of(new Amortization(LocalDate.of(2026, 7, 15), 20),
                        new Amortization(LocalDate.of(2027, 1, 15), 20)))
                .build();
        Schedule s = ScheduleGenerator.generate(b);
        double principal = s.periods().stream().mapToDouble(CouponPeriod::principalAmount).sum();
        assertEquals(100.0, principal, 1e-12);
        CouponPeriod after = s.periods().stream()
                .filter(p -> p.accrualStart().equals(LocalDate.of(2026, 7, 15))).findFirst().orElseThrow();
        assertEquals(80.0, after.notional(), 0.0);
        assertEquals(60.0, s.periods().get(s.periods().size() - 1).principalAmount(), 1e-12);
    }

    @Test
    @DisplayName("Amortization must fall on a coupon date and leave principal outstanding")
    void amortizationValidation() {
        Bond offGrid = Bond.builder("X").issue(LocalDate.of(2026, 1, 15)).maturity(LocalDate.of(2028, 1, 15))
                .coupon(0.1).amortization(List.of(new Amortization(LocalDate.of(2026, 7, 16), 10))).build();
        assertThrows(IllegalArgumentException.class, () -> ScheduleGenerator.generate(offGrid));
        assertThrows(IllegalArgumentException.class, () -> Bond.builder("Y").issue(LocalDate.of(2026, 1, 15))
                .maturity(LocalDate.of(2028, 1, 15)).coupon(0.1)
                .amortization(List.of(new Amortization(LocalDate.of(2026, 7, 15), 100))).build());
    }

    @Test
    @DisplayName("Step-up coupon applies from its effective date")
    void stepUp() {
        Bond b = TestBonds.bullet("STEP", 0.08).steps(List.of(new CouponStep(LocalDate.of(2025, 1, 15), 0.09))).build();
        for (CouponPeriod p : ScheduleGenerator.generate(b).periods()) {
            double expected = p.accrualStart().isBefore(LocalDate.of(2025, 1, 15)) ? 0.08 : 0.09;
            assertEquals(expected, p.couponRate(), 0.0);
        }
    }

    @Test
    @DisplayName("Invariants on 5,000 random bonds: contiguous, increasing, ends at maturity, principal == face")
    void randomInvariants() {
        SplittableRandom rnd = new SplittableRandom(7);
        for (int i = 0; i < 5_000; i++) {
            Bond b = SyntheticBonds.randomBond(rnd, "R" + i);
            Schedule s = ScheduleGenerator.generate(b);
            List<CouponPeriod> ps = s.periods();
            assertEquals(b.issueDate(), ps.get(0).accrualStart());
            assertEquals(b.maturityDate(), ps.get(ps.size() - 1).accrualEnd());
            double principal = 0;
            for (int k = 0; k < ps.size(); k++) {
                CouponPeriod p = ps.get(k);
                assertTrue(p.accrualEnd().isAfter(p.accrualStart()), b.id());
                if (k > 0) {
                    assertEquals(ps.get(k - 1).accrualEnd(), p.accrualStart(), b.id());
                }
                assertTrue(p.accrualFraction() > 0, b.id());
                assertTrue(p.couponAmount() >= 0, b.id());
                assertTrue(b.calendar().isBusinessDay(p.paymentDate())
                        || b.paymentConvention() == com.yubi.bondengine.core.calendar.BusinessDayConvention.UNADJUSTED, b.id());
                principal += p.principalAmount();
            }
            assertEquals(b.faceValue(), principal, b.faceValue() * 1e-12, b.id());
        }
    }
}
