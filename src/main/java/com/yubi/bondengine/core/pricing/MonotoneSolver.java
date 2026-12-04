package com.yubi.bondengine.core.pricing;

import java.util.function.DoubleUnaryOperator;

/**
 * Safeguarded Newton-Raphson root finder for strictly decreasing functions (price vs. yield, price vs. spread).
 *
 * <p>Newton converges quadratically near the root but can overshoot on long, low-coupon bonds.
 * We keep a bracket [lo, hi] that always contains the root; any Newton step leaving the bracket
 * is replaced by bisection. That guarantees convergence for every monotone input
 * and keeps Newton's speed in the normal case.
 */
public final class MonotoneSolver {

    public static final int MAX_ITERATIONS = 200;

    private MonotoneSolver() {
    }

    /**
     * Finds x with f(x) = target where f is strictly decreasing on (lo, +inf).
     *
     * @param f     the function
     * @param df    its derivative (negative)
     * @param guess starting point
     * @param lo    lower bound of the domain (exclusive), f(lo) must exceed target
     */
    public static double solveDecreasing(DoubleUnaryOperator f, DoubleUnaryOperator df,
                                         double target, double guess, double lo) {
        if (!Double.isFinite(target) || target <= 0) {
            throw new PricingException("target price must be finite and > 0, got " + target);
        }
        double hi = Math.max(guess, 0.0) + 1.0;
        int expansions = 0;
        while (f.applyAsDouble(hi) > target) {
            hi = hi * 2 + 1;
            if (++expansions > 60) {
                throw new PricingException("could not bracket root: price too low for any yield");
            }
        }
        double fLo = f.applyAsDouble(lo);
        if (Double.isFinite(fLo) && fLo < target) {
            throw new PricingException("could not bracket root: price too high for any admissible yield");
        }
        double tol = Math.abs(target) * 1e-14;
        double x = (guess > lo && guess < hi) ? guess : 0.5 * (lo + hi);
        for (int i = 0; i < MAX_ITERATIONS; i++) {
            double fx = f.applyAsDouble(x) - target;
            if (Math.abs(fx) <= tol) {
                return x;
            }
            if (fx > 0) {
                lo = x; // value too high -> root is to the right
            } else {
                hi = x;
            }
            double d = df.applyAsDouble(x);
            double next = x - fx / d;
            if (!(next > lo && next < hi)) {
                next = 0.5 * (lo + hi);
            }
            if (Math.abs(next - x) <= 1e-16 * (1 + Math.abs(x))) {
                return next;
            }
            x = next;
        }
        throw new PricingException("solver did not converge in " + MAX_ITERATIONS + " iterations");
    }
}
