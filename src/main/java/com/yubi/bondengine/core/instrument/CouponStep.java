package com.yubi.bondengine.core.instrument;

import java.time.LocalDate;
import java.util.Objects;

/** Step-up / step-down coupon: {@code rate} applies to accrual periods starting on or after {@code effectiveFrom}. */
public record CouponStep(LocalDate effectiveFrom, double rate) {
    public CouponStep {
        Objects.requireNonNull(effectiveFrom, "effectiveFrom");
        if (!Double.isFinite(rate) || rate < 0 || rate > 1) {
            throw new IllegalArgumentException("step rate must be in [0, 1] (decimal), got " + rate);
        }
    }
}
