package com.yubi.bondengine;

import com.yubi.bondengine.core.calendar.BusinessCalendar;
import com.yubi.bondengine.core.calendar.BusinessDayConvention;
import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.Frequency;
import com.yubi.bondengine.core.instrument.YieldConvention;

import java.time.LocalDate;

/** Shared fixtures for tests. */
public final class TestBonds {

    private TestBonds() {
    }

    /** Excel/SIFMA style bond: unadjusted dates, no calendar, simple yield in the final period. */
    public static Bond.Builder excel(String id, LocalDate issue, LocalDate maturity, double coupon, DayCount dc) {
        return Bond.builder(id).issue(issue).maturity(maturity).coupon(coupon).dayCount(dc)
                .frequency(Frequency.SEMI_ANNUAL)
                .paymentConvention(BusinessDayConvention.UNADJUSTED).calendar(BusinessCalendar.NONE)
                .endOfMonth(false).yieldConvention(YieldConvention.SIMPLE_IN_FINAL_PERIOD);
    }

    /** Plain semi-annual bullet with regular dates. */
    public static Bond.Builder bullet(String id, double coupon) {
        return Bond.builder(id).issue(LocalDate.of(2020, 1, 15)).maturity(LocalDate.of(2030, 1, 15)).coupon(coupon)
                .dayCount(DayCount.ACT_ACT_ICMA).paymentConvention(BusinessDayConvention.UNADJUSTED)
                .calendar(BusinessCalendar.NONE).endOfMonth(false);
    }
}
