package com.yubi.bondengine.core.pricing;

import java.util.Objects;

/**
 * Market input for one pricing call.
 * YIELD is a decimal (0.065), prices are % of outstanding notional (98.75),
 * Z_SPREAD is in basis points over the supplied zero curve.
 */
public record Quote(Type type, double value) {

    public enum Type { YIELD, CLEAN_PRICE, DIRTY_PRICE, Z_SPREAD }

    public Quote {
        Objects.requireNonNull(type, "type");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("quote value must be finite");
        }
        if ((type == Type.CLEAN_PRICE || type == Type.DIRTY_PRICE) && value <= 0) {
            throw new IllegalArgumentException("price must be > 0");
        }
    }

    public static Quote yield(double y) { return new Quote(Type.YIELD, y); }
    public static Quote cleanPrice(double p) { return new Quote(Type.CLEAN_PRICE, p); }
    public static Quote dirtyPrice(double p) { return new Quote(Type.DIRTY_PRICE, p); }
    public static Quote zSpreadBp(double bp) { return new Quote(Type.Z_SPREAD, bp); }
}
