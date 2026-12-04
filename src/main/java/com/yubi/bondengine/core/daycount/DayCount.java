package com.yubi.bondengine.core.daycount;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Day-count conventions. {@link #days} gives the convention's day numerator; {@link #yearFraction}
 * gives the accrual year fraction for conventions that do not need a coupon schedule.
 * ACT/ACT ICMA needs the coupon grid and is resolved in
 * {@link com.yubi.bondengine.core.schedule.CouponGrid}.
 */
public enum DayCount {
    /** 30/360 US (SIFMA bond basis, Excel basis 0, with the last-day-of-February rules). */
    THIRTY_360_US,
    /** 30E/360 Eurobond basis (Excel basis 4). */
    THIRTY_E_360,
    /** Actual/360 (money market). */
    ACT_360,
    /** Actual/365 Fixed. */
    ACT_365F,
    /** Actual/Actual ISDA: splits the period by calendar year (365 vs 366 day years). */
    ACT_ACT_ISDA,
    /** Actual/Actual ICMA (ISMA-99): actual days over actual days in the coupon period. */
    ACT_ACT_ICMA;

    public boolean isThirty360() {
        return this == THIRTY_360_US || this == THIRTY_E_360;
    }

    /** Day numerator between d1 and d2 (d1 <= d2) under this convention. */
    public long days(LocalDate d1, LocalDate d2) {
        if (d2.isBefore(d1)) {
            throw new IllegalArgumentException("d2 before d1: " + d1 + " > " + d2);
        }
        return switch (this) {
            case THIRTY_360_US -> thirty360Us(d1, d2);
            case THIRTY_E_360 -> thirtyE360(d1, d2);
            default -> ChronoUnit.DAYS.between(d1, d2);
        };
    }

    /** Accrual year fraction. Not defined for ACT_ACT_ICMA without a schedule. */
    public double yearFraction(LocalDate d1, LocalDate d2) {
        return switch (this) {
            case THIRTY_360_US, THIRTY_E_360, ACT_360 -> days(d1, d2) / 360.0;
            case ACT_365F -> days(d1, d2) / 365.0;
            case ACT_ACT_ISDA -> actActIsda(d1, d2);
            case ACT_ACT_ICMA -> throw new UnsupportedOperationException(
                    "ACT/ACT ICMA needs the coupon schedule; use CouponGrid.accrualFraction");
        };
    }

    private static long thirty360Us(LocalDate d1, LocalDate d2) {
        int dd1 = d1.getDayOfMonth();
        int dd2 = d2.getDayOfMonth();
        boolean lastFeb1 = isLastDayOfFebruary(d1);
        boolean lastFeb2 = isLastDayOfFebruary(d2);
        if (lastFeb1 && lastFeb2) {
            dd2 = 30;
        }
        if (lastFeb1) {
            dd1 = 30;
        }
        if (dd2 == 31 && dd1 >= 30) {
            dd2 = 30;
        }
        if (dd1 == 31) {
            dd1 = 30;
        }
        return 360L * (d2.getYear() - d1.getYear()) + 30L * (d2.getMonthValue() - d1.getMonthValue()) + (dd2 - dd1);
    }

    private static long thirtyE360(LocalDate d1, LocalDate d2) {
        int dd1 = Math.min(d1.getDayOfMonth(), 30);
        int dd2 = Math.min(d2.getDayOfMonth(), 30);
        return 360L * (d2.getYear() - d1.getYear()) + 30L * (d2.getMonthValue() - d1.getMonthValue()) + (dd2 - dd1);
    }

    private static double actActIsda(LocalDate d1, LocalDate d2) {
        if (d1.equals(d2)) {
            return 0.0;
        }
        double sum = 0.0;
        LocalDate cursor = d1;
        while (cursor.getYear() < d2.getYear()) {
            LocalDate nextYear = LocalDate.of(cursor.getYear() + 1, 1, 1);
            sum += ChronoUnit.DAYS.between(cursor, nextYear) / (double) cursor.lengthOfYear();
            cursor = nextYear;
        }
        sum += ChronoUnit.DAYS.between(cursor, d2) / (double) cursor.lengthOfYear();
        return sum;
    }

    public static boolean isLastDayOfFebruary(LocalDate d) {
        return d.getMonthValue() == 2 && d.getDayOfMonth() == d.lengthOfMonth();
    }
}
