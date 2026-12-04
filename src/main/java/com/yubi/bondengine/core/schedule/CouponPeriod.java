package com.yubi.bondengine.core.schedule;

import java.time.LocalDate;

/**
 * One accrual period of the cash-flow schedule.
 *
 * @param accrualStart    unadjusted accrual start
 * @param accrualEnd      unadjusted accrual end (the coupon date used for accrual and discounting)
 * @param paymentDate     business-day adjusted payment date
 * @param couponRate      rate in force for this period (step-ups resolved)
 * @param notional        outstanding principal during the period
 * @param accrualFraction year fraction of the period under the bond's day count
 * @param couponAmount    notional * couponRate * accrualFraction
 * @param principalAmount principal repaid at the end of the period
 */
public record CouponPeriod(
        LocalDate accrualStart,
        LocalDate accrualEnd,
        LocalDate paymentDate,
        double couponRate,
        double notional,
        double accrualFraction,
        double couponAmount,
        double principalAmount) {

    public double totalAmount() {
        return couponAmount + principalAmount;
    }

    public boolean contains(LocalDate d) {
        return !d.isBefore(accrualStart) && d.isBefore(accrualEnd);
    }
}
