package com.yubi.bondengine.core.pricing;

import java.time.LocalDate;

/**
 * A future cash flow as seen from the settlement date.
 *
 * @param periods        discounting exponent in coupon periods (from settlement to the unadjusted coupon date)
 * @param presentValue   flow discounted at the solved/quoted yield
 */
public record CashFlow(LocalDate couponDate, LocalDate paymentDate, double coupon, double principal,
                       double periods, double presentValue) {
    public double total() {
        return coupon + principal;
    }
}
