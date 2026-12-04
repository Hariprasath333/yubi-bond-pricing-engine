package com.yubi.bondengine.core;

import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.schedule.CouponGrid;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DayCountTest {

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    @Test
    @DisplayName("30/360 US applies the last-day-of-February and 31st rules")
    void thirty360Us() {
        assertEquals(180, DayCount.THIRTY_360_US.days(d("2008-02-15"), d("2008-08-15")));
        assertEquals(180, DayCount.THIRTY_360_US.days(d("2007-02-28"), d("2007-08-31"))); // Feb EOM -> 30, then 31 -> 30
        assertEquals(360, DayCount.THIRTY_360_US.days(d("2007-02-28"), d("2008-02-29"))); // both last-of-Feb
        assertEquals(28, DayCount.THIRTY_360_US.days(d("2006-01-31"), d("2006-02-28")));
        assertEquals(31, DayCount.THIRTY_360_US.days(d("2006-01-30"), d("2006-03-01")));
        assertEquals(0.5, DayCount.THIRTY_360_US.yearFraction(d("2008-02-15"), d("2008-08-15")), 0.0);
    }

    @Test
    @DisplayName("30E/360 caps both day-of-month values at 30")
    void thirtyE360() {
        assertEquals(28, DayCount.THIRTY_E_360.days(d("2006-01-31"), d("2006-02-28")));
        assertEquals(178, DayCount.THIRTY_E_360.days(d("2006-08-31"), d("2007-02-28")));
        assertEquals(180, DayCount.THIRTY_E_360.days(d("2007-01-31"), d("2007-07-31")));
    }

    @Test
    @DisplayName("ACT/ACT ISDA splits by calendar year (ISDA 2006 worked example)")
    void actActIsda() {
        // 61 days in 2003 (non-leap) + 121 days in 2004 (leap)
        assertEquals(61 / 365.0 + 121 / 366.0, DayCount.ACT_ACT_ISDA.yearFraction(d("2003-11-01"), d("2004-05-01")), 1e-15);
        assertEquals(0.497724380567, DayCount.ACT_ACT_ISDA.yearFraction(d("2003-11-01"), d("2004-05-01")), 1e-12);
        assertEquals(1.0, DayCount.ACT_ACT_ISDA.yearFraction(d("2004-01-01"), d("2005-01-01")), 1e-15);
    }

    @Test
    @DisplayName("ACT/ACT ICMA: a regular semi-annual period is exactly 0.5 regardless of its length in days")
    void actActIcma() {
        CouponGrid grid = new CouponGrid(d("2004-05-01"), 6, false, DayCount.ACT_ACT_ICMA);
        assertEquals(0.5, grid.accrualFraction(d("2003-11-01"), d("2004-05-01")), 0.0);
        // 2003-11-01 -> 2004-02-01 = 92 of 182 days
        assertEquals(0.5 * 92 / 182.0, grid.accrualFraction(d("2003-11-01"), d("2004-02-01")), 1e-15);
        assertThrows(UnsupportedOperationException.class,
                () -> DayCount.ACT_ACT_ICMA.yearFraction(d("2003-11-01"), d("2004-05-01")));
    }

    @Test
    @DisplayName("ACT/360 and ACT/365F")
    void actFixed() {
        assertEquals(182 / 360.0, DayCount.ACT_360.yearFraction(d("2003-11-01"), d("2004-05-01")), 0.0);
        assertEquals(182 / 365.0, DayCount.ACT_365F.yearFraction(d("2003-11-01"), d("2004-05-01")), 0.0);
    }

    @Test
    @DisplayName("Reversed dates are rejected")
    void reversed() {
        assertThrows(IllegalArgumentException.class, () -> DayCount.ACT_360.days(d("2020-01-02"), d("2020-01-01")));
    }
}
