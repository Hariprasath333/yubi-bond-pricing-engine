package com.yubi.bondengine.core.schedule;

import com.yubi.bondengine.core.instrument.Bond;

import java.time.LocalDate;
import java.util.List;

/** Immutable, thread-safe cash-flow schedule of a bond. Safe to cache and share across threads. */
public record Schedule(Bond bond, CouponGrid grid, List<CouponPeriod> periods) {

    public Schedule {
        periods = List.copyOf(periods);
    }

    /** Index of the period with accrualStart <= date < accrualEnd. */
    public int periodIndexContaining(LocalDate date) {
        int lo = 0;
        int hi = periods.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            CouponPeriod p = periods.get(mid);
            if (date.isBefore(p.accrualStart())) {
                hi = mid - 1;
            } else if (!date.isBefore(p.accrualEnd())) {
                lo = mid + 1;
            } else {
                return mid;
            }
        }
        throw new IllegalArgumentException("date " + date + " outside bond life ["
                + bond.issueDate() + ", " + bond.maturityDate() + ")");
    }
}
