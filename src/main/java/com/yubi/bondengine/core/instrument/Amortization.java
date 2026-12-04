package com.yubi.bondengine.core.instrument;

import java.time.LocalDate;
import java.util.Objects;

/** Scheduled partial principal repayment (sinking fund) on an unadjusted coupon date. */
public record Amortization(LocalDate date, double amount) {
    public Amortization {
        Objects.requireNonNull(date, "date");
        if (!Double.isFinite(amount) || amount <= 0) {
            throw new IllegalArgumentException("amortization amount must be > 0, got " + amount);
        }
    }
}
