package com.yubi.bondengine.core.instrument;

/** Coupon frequency. Zero-coupon bonds still carry a compounding frequency for yield quoting. */
public enum Frequency {
    ANNUAL(1),
    SEMI_ANNUAL(2),
    QUARTERLY(4),
    MONTHLY(12);

    private final int perYear;

    Frequency(int perYear) {
        this.perYear = perYear;
    }

    public int perYear() {
        return perYear;
    }

    public int months() {
        return 12 / perYear;
    }

    public static Frequency ofPerYear(int n) {
        for (Frequency f : values()) {
            if (f.perYear == n) {
                return f;
            }
        }
        throw new IllegalArgumentException("unsupported frequency: " + n);
    }
}
