package com.yubi.bondengine.core.schedule;

import com.yubi.bondengine.core.daycount.DayCount;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * The regular (quasi-)coupon grid anchored at maturity: q(k) = maturity - k * tenor.
 *
 * <p>Every date is computed directly from maturity, never by stepping from the previous date.
 * Stepping (31 Jan -> 28 Feb -> 28 Mar ...) drifts the day of month; anchoring does not.
 *
 * <p>The grid answers two questions the whole engine depends on:
 * <ul>
 *   <li>{@link #periods}: how many coupon periods lie between two dates (the discounting exponent).
 *       Days in each grid interval are measured with the bond's day count, so regular periods give
 *       exactly DSC/E as in SIFMA/Excel, and irregular stubs are measured against their notional
 *       (quasi-coupon) periods as ICMA Rule 251 requires.</li>
 *   <li>{@link #accrualFraction}: the year fraction used for coupon amounts and accrued interest.</li>
 * </ul>
 */
public final class CouponGrid {

    private final LocalDate maturity;
    private final int months;
    private final int perYear;
    private final boolean endOfMonth;
    private final DayCount dayCount;

    public CouponGrid(LocalDate maturity, int months, boolean endOfMonth, DayCount dayCount) {
        if (months <= 0 || 12 % months != 0) {
            throw new IllegalArgumentException("months must divide 12: " + months);
        }
        this.maturity = maturity;
        this.months = months;
        this.perYear = 12 / months;
        this.endOfMonth = endOfMonth && maturity.getDayOfMonth() == maturity.lengthOfMonth();
        this.dayCount = dayCount;
    }

    /** Grid date k periods before maturity (k may be negative for dates after maturity). */
    public LocalDate dateBack(int k) {
        LocalDate d = maturity.minusMonths((long) k * months);
        return endOfMonth ? d.withDayOfMonth(d.lengthOfMonth()) : d;
    }

    /** Smallest k such that dateBack(k) <= date, i.e. date lies in [dateBack(k), dateBack(k - 1)). */
    public int indexAtOrBefore(LocalDate date) {
        long monthGap = ChronoUnit.MONTHS.between(date, maturity);
        int k = (int) Math.max(0, monthGap / months);
        while (dateBack(k).isAfter(date)) {
            k++;
        }
        while (!dateBack(k - 1).isAfter(date)) {
            k--;
        }
        return k;
    }

    /** Number of coupon periods (fractional) between d1 and d2, d1 <= d2. */
    public double periods(LocalDate d1, LocalDate d2) {
        if (d2.isBefore(d1)) {
            throw new IllegalArgumentException("d2 before d1");
        }
        if (d1.equals(d2)) {
            return 0.0;
        }
        double sum = 0.0;
        LocalDate cursor = d1;
        int k = indexAtOrBefore(d1);
        while (cursor.isBefore(d2)) {
            LocalDate segStart = dateBack(k);
            LocalDate segEnd = dateBack(k - 1);
            LocalDate end = segEnd.isBefore(d2) ? segEnd : d2;
            if (cursor.equals(segStart) && end.equals(segEnd)) {
                sum += 1.0; // whole regular period: exact, no rounding noise
            } else {
                sum += (double) measure(cursor, end) / measure(segStart, segEnd);
            }
            cursor = end;
            k--;
        }
        return sum;
    }

    /** Accrual year fraction for coupon amounts and accrued interest. */
    public double accrualFraction(LocalDate d1, LocalDate d2) {
        if (dayCount == DayCount.ACT_ACT_ICMA) {
            return periods(d1, d2) / perYear;
        }
        return dayCount.yearFraction(d1, d2);
    }

    private long measure(LocalDate a, LocalDate b) {
        return dayCount.isThirty360() ? dayCount.days(a, b) : ChronoUnit.DAYS.between(a, b);
    }

    public int perYear() {
        return perYear;
    }

    public LocalDate maturity() {
        return maturity;
    }
}
