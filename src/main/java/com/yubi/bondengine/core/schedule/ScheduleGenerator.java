package com.yubi.bondengine.core.schedule;

import com.yubi.bondengine.core.instrument.Amortization;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.CouponStep;
import com.yubi.bondengine.core.instrument.StubType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the cash-flow schedule by generating coupon dates backward from maturity
 * (market standard for bonds), so any irregularity lands in the first period as a stub.
 */
public final class ScheduleGenerator {

    private ScheduleGenerator() {
    }

    public static Schedule generate(Bond bond) {
        CouponGrid grid = new CouponGrid(bond.maturityDate(), bond.frequency().months(),
                bond.endOfMonth(), bond.dayCount());

        // Boundaries strictly after issue, collected backward then reversed.
        List<LocalDate> boundaries = new ArrayList<>();
        int k = 0;
        LocalDate d = grid.dateBack(k);
        while (d.isAfter(bond.issueDate())) {
            boundaries.add(d);
            d = grid.dateBack(++k);
        }
        boolean hasStub = d.isBefore(bond.issueDate());
        boundaries.add(bond.issueDate());
        java.util.Collections.reverse(boundaries); // [issue, c1, c2, ..., maturity]

        if (hasStub && bond.stubType() == StubType.LONG_FIRST && boundaries.size() > 2) {
            boundaries.remove(1); // merge short stub into the following period
        }

        Map<LocalDate, Double> amortByDate = new HashMap<>();
        for (Amortization a : bond.amortization()) {
            amortByDate.put(a.date(), a.amount());
        }

        List<CouponPeriod> periods = new ArrayList<>(boundaries.size() - 1);
        double outstanding = bond.faceValue();
        int matched = 0;
        for (int i = 0; i < boundaries.size() - 1; i++) {
            LocalDate start = boundaries.get(i);
            LocalDate end = boundaries.get(i + 1);
            boolean last = i == boundaries.size() - 2;
            double rate = rateFor(bond, start);
            double frac = grid.accrualFraction(start, end);
            double coupon = outstanding * rate * frac;
            double principal;
            if (last) {
                principal = outstanding; // redeem everything left; guarantees sum(principal) == face
            } else {
                Double amort = amortByDate.get(end);
                principal = amort == null ? 0.0 : amort;
                if (amort != null) {
                    matched++;
                }
            }
            LocalDate pay = bond.paymentConvention().adjust(end, bond.calendar());
            periods.add(new CouponPeriod(start, end, pay, rate, outstanding, frac, coupon, principal));
            outstanding -= principal;
        }
        if (matched != amortByDate.size()) {
            throw new IllegalArgumentException("every amortization date must be a coupon date of bond " + bond.id());
        }
        return new Schedule(bond, grid, periods);
    }

    private static double rateFor(Bond bond, LocalDate periodStart) {
        double rate = bond.couponRate();
        for (CouponStep s : bond.couponSteps()) {
            if (!s.effectiveFrom().isAfter(periodStart)) {
                rate = s.rate();
            } else {
                break;
            }
        }
        return rate;
    }
}
