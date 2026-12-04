package com.yubi.bondengine.core.pricing;

import java.time.LocalDate;
import java.util.List;

/**
 * Output of one pricing call. Prices and accrued are % of the outstanding notional (per 100),
 * yields are decimals, durations are in years, DV01 is the price change per 100 for a 1bp move.
 *
 * @param priceYieldElasticity (dP/P) / (dy/y) = -modifiedDuration * yield: the % price change for a 1% relative
 *                             change in yield, i.e. the price elasticity of the bond's demand price to its yield
 * @param zSpreadBp            spread over the zero curve in bp (null when no curve supplied)
 * @param effectiveDuration    duration to a parallel curve shift at constant z-spread (null when no curve)
 */
public record PricingResult(
        String bondId,
        LocalDate settlementDate,
        Quote.Type quoteType,
        double cleanPrice,
        double dirtyPrice,
        double accruedInterest,
        long accruedDays,
        double yieldToMaturity,
        double macaulayDuration,
        double modifiedDuration,
        double convexity,
        double dv01,
        double priceYieldElasticity,
        Double zSpreadBp,
        Double effectiveDuration,
        double outstandingNotional,
        double dirtyAmount,
        boolean exCoupon,
        LocalDate nextCouponDate,
        List<CashFlow> cashFlows) {

    public PricingResult {
        cashFlows = cashFlows == null ? List.of() : List.copyOf(cashFlows);
    }
}
