package com.yubi.bondengine.eval;

import com.yubi.bondengine.batch.BatchPricer;
import com.yubi.bondengine.core.calendar.BusinessCalendar;
import com.yubi.bondengine.core.calendar.BusinessDayConvention;
import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.instrument.Amortization;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.CouponStep;
import com.yubi.bondengine.core.instrument.Frequency;
import com.yubi.bondengine.core.instrument.StubType;
import com.yubi.bondengine.core.instrument.YieldConvention;
import com.yubi.bondengine.core.pricing.Quote;
import com.yubi.bondengine.core.pricing.ZeroCurve;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Seeded generator of random but valid bonds covering every supported convention.
 * Used for stress tests and benchmarks, so the engine is exercised on data it was never tuned on.
 */
public final class SyntheticBonds {

    private SyntheticBonds() {
    }

    public static Bond randomBond(SplittableRandom rnd, String id) {
        LocalDate issue = LocalDate.of(2012, 1, 1).plusDays(rnd.nextInt(0, 365 * 14));
        int tenorMonths = rnd.nextInt(6, 12 * 30 + 1);
        LocalDate maturity = issue.plusMonths(tenorMonths).plusDays(rnd.nextInt(0, 28));
        Frequency freq = Frequency.values()[rnd.nextInt(Frequency.values().length)];
        boolean zero = rnd.nextInt(10) == 0;
        double coupon = zero ? 0.0 : round4(rnd.nextDouble(0.001, 0.14));

        List<CouponStep> steps = new ArrayList<>();
        if (!zero && rnd.nextInt(8) == 0) {
            LocalDate stepDate = issue.plusMonths(tenorMonths / 2);
            steps.add(new CouponStep(stepDate, round4(coupon + rnd.nextDouble(-0.001, 0.02))));
        }

        Bond.Builder b = Bond.builder(id)
                .issue(issue)
                .maturity(maturity)
                .coupon(coupon)
                .frequency(freq)
                .dayCount(DayCount.values()[rnd.nextInt(DayCount.values().length)])
                .paymentConvention(BusinessDayConvention.values()[rnd.nextInt(BusinessDayConvention.values().length)])
                .calendar(rnd.nextBoolean() ? BusinessCalendar.WEEKENDS_ONLY : BusinessCalendar.NONE)
                .endOfMonth(rnd.nextBoolean())
                .stub(rnd.nextBoolean() ? StubType.SHORT_FIRST : StubType.LONG_FIRST)
                .face(rnd.nextBoolean() ? 100.0 : 1_000_000.0)
                .exCouponDays(rnd.nextInt(5) == 0 ? rnd.nextInt(1, 15) : 0)
                .yieldConvention(rnd.nextBoolean() ? YieldConvention.COMPOUNDED : YieldConvention.SIMPLE_IN_FINAL_PERIOD)
                .steps(steps);

        Bond plain = b.build();
        if (!zero && rnd.nextInt(8) == 0) {
            // Amortize 10% of face on up to three coupon dates in the second half of the bond's life.
            var periods = com.yubi.bondengine.core.schedule.ScheduleGenerator.generate(plain).periods();
            List<Amortization> am = new ArrayList<>();
            for (int i = periods.size() / 2; i < periods.size() - 1 && am.size() < 3; i++) {
                am.add(new Amortization(periods.get(i).accrualEnd(), plain.faceValue() * 0.10));
            }
            if (!am.isEmpty()) {
                return b.amortization(am).build();
            }
        }
        return plain;
    }

    public static LocalDate randomSettlement(SplittableRandom rnd, Bond bond) {
        long span = bond.maturityDate().toEpochDay() - bond.issueDate().toEpochDay();
        return bond.issueDate().plusDays(rnd.nextLong(0, span));
    }

    public static List<BatchPricer.Request> requests(long seed, int n, ZeroCurve curve) {
        SplittableRandom rnd = new SplittableRandom(seed);
        List<BatchPricer.Request> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Bond bond = randomBond(rnd, "SYN-" + i);
            Quote q = Quote.yield(round4(rnd.nextDouble(-0.005, 0.15)));
            out.add(new BatchPricer.Request(bond, randomSettlement(rnd, bond), q, curve, false));
        }
        return out;
    }

    private static double round4(double x) {
        return Math.round(x * 10_000.0) / 10_000.0;
    }
}
