package com.yubi.bondengine.core.pricing;

import java.util.Arrays;

/**
 * Zero-coupon discount curve: continuously compounded zero rates at pillar times (years, ACT/365F).
 * Interpolation is linear in r(t)*t, which is log-linear in discount factors and gives piecewise
 * flat forward rates. Outside the pillars the zero rate is held flat.
 */
public final class ZeroCurve {

    private final double[] times;
    private final double[] rates;

    public ZeroCurve(double[] times, double[] rates) {
        if (times == null || rates == null || times.length == 0 || times.length != rates.length) {
            throw new IllegalArgumentException("curve needs equal, non-empty times and rates");
        }
        for (int i = 0; i < times.length; i++) {
            if (!(times[i] > 0) || !Double.isFinite(times[i])) {
                throw new IllegalArgumentException("pillar times must be finite and > 0");
            }
            if (!Double.isFinite(rates[i]) || Math.abs(rates[i]) > 1) {
                throw new IllegalArgumentException("zero rates must be finite decimals within [-1, 1]");
            }
            if (i > 0 && !(times[i] > times[i - 1])) {
                throw new IllegalArgumentException("pillar times must be strictly increasing");
            }
        }
        this.times = times.clone();
        this.rates = rates.clone();
    }

    public double zeroRate(double t) {
        if (t <= times[0]) {
            return rates[0];
        }
        int n = times.length;
        if (t >= times[n - 1]) {
            return rates[n - 1];
        }
        int i = Arrays.binarySearch(times, t);
        if (i >= 0) {
            return rates[i];
        }
        int hi = -i - 1;
        int lo = hi - 1;
        double rtLo = rates[lo] * times[lo];
        double rtHi = rates[hi] * times[hi];
        double w = (t - times[lo]) / (times[hi] - times[lo]);
        return (rtLo + w * (rtHi - rtLo)) / t;
    }

    public double discountFactor(double t) {
        if (t <= 0) {
            return 1.0;
        }
        return StrictMath.exp(-zeroRate(t) * t);
    }

    public ZeroCurve shifted(double bump) {
        double[] r = rates.clone();
        for (int i = 0; i < r.length; i++) {
            r[i] += bump;
        }
        return new ZeroCurve(times, r);
    }

    public double[] times() {
        return times.clone();
    }

    public double[] rates() {
        return rates.clone();
    }
}
