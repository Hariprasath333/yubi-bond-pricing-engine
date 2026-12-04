package com.yubi.bondengine.core.instrument;

/** How yield-to-maturity discounts cash flows. */
public enum YieldConvention {
    /** Compound at the coupon frequency for every flow: P = sum CF / (1 + y/f)^t. */
    COMPOUNDED,
    /**
     * Street convention used by SIFMA and Excel PRICE/YIELD: compounded, except when only one
     * coupon period remains, where simple interest is used: P = CF / (1 + t * y/f).
     */
    SIMPLE_IN_FINAL_PERIOD
}
