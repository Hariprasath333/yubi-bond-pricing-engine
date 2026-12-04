package com.yubi.bondengine.core.instrument;

import com.yubi.bondengine.core.calendar.BusinessCalendar;
import com.yubi.bondengine.core.calendar.BusinessDayConvention;
import com.yubi.bondengine.core.daycount.DayCount;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Immutable term sheet of a fixed-rate bond. Covers bullet, zero-coupon (couponRate = 0),
 * step-up/step-down and amortizing (sinking-fund) structures. Rates are decimals (0.0725 = 7.25%).
 * All validation happens here, so an invalid bond can never reach the pricer.
 */
public record Bond(
        String id,
        LocalDate issueDate,
        LocalDate maturityDate,
        double couponRate,
        Frequency frequency,
        DayCount dayCount,
        BusinessDayConvention paymentConvention,
        BusinessCalendar calendar,
        boolean endOfMonth,
        StubType stubType,
        double faceValue,
        int exCouponDays,
        YieldConvention yieldConvention,
        List<CouponStep> couponSteps,
        List<Amortization> amortization) {

    public Bond {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(issueDate, "issueDate");
        Objects.requireNonNull(maturityDate, "maturityDate");
        Objects.requireNonNull(frequency, "frequency");
        Objects.requireNonNull(dayCount, "dayCount");
        Objects.requireNonNull(paymentConvention, "paymentConvention");
        Objects.requireNonNull(calendar, "calendar");
        Objects.requireNonNull(stubType, "stubType");
        Objects.requireNonNull(yieldConvention, "yieldConvention");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (!maturityDate.isAfter(issueDate)) {
            throw new IllegalArgumentException("maturityDate must be after issueDate");
        }
        if (!Double.isFinite(couponRate) || couponRate < 0 || couponRate > 1) {
            throw new IllegalArgumentException("couponRate must be a decimal in [0, 1], got " + couponRate);
        }
        if (!Double.isFinite(faceValue) || faceValue <= 0) {
            throw new IllegalArgumentException("faceValue must be > 0");
        }
        if (exCouponDays < 0 || exCouponDays > 31) {
            throw new IllegalArgumentException("exCouponDays must be in [0, 31]");
        }
        couponSteps = couponSteps == null ? List.of() : sorted(couponSteps, Comparator.comparing(CouponStep::effectiveFrom));
        amortization = amortization == null ? List.of() : sorted(amortization, Comparator.comparing(Amortization::date));
        double amortTotal = 0;
        LocalDate prev = null;
        for (Amortization a : amortization) {
            if (prev != null && !a.date().isAfter(prev)) {
                throw new IllegalArgumentException("duplicate amortization date " + a.date());
            }
            if (!a.date().isAfter(issueDate) || !a.date().isBefore(maturityDate)) {
                throw new IllegalArgumentException("amortization date must be strictly between issue and maturity: " + a.date());
            }
            amortTotal += a.amount();
            prev = a.date();
        }
        // The remainder is redeemed at maturity, so scheduled amortization must leave something outstanding.
        if (amortTotal >= faceValue * (1 - 1e-12)) {
            throw new IllegalArgumentException("amortization total " + amortTotal + " must be < faceValue " + faceValue);
        }
    }

    private static <T> List<T> sorted(List<T> in, Comparator<T> c) {
        List<T> copy = new ArrayList<>(in);
        copy.sort(c);
        return List.copyOf(copy);
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    /** Fluent builder with market-standard defaults (semi-annual, 30/360 US, face 100). */
    public static final class Builder {
        private final String id;
        private LocalDate issueDate;
        private LocalDate maturityDate;
        private double couponRate;
        private Frequency frequency = Frequency.SEMI_ANNUAL;
        private DayCount dayCount = DayCount.THIRTY_360_US;
        private BusinessDayConvention paymentConvention = BusinessDayConvention.FOLLOWING;
        private BusinessCalendar calendar = BusinessCalendar.WEEKENDS_ONLY;
        private boolean endOfMonth = true;
        private StubType stubType = StubType.SHORT_FIRST;
        private double faceValue = 100.0;
        private int exCouponDays = 0;
        private YieldConvention yieldConvention = YieldConvention.COMPOUNDED;
        private List<CouponStep> couponSteps = List.of();
        private List<Amortization> amortization = List.of();

        private Builder(String id) {
            this.id = id;
        }

        public Builder issue(LocalDate d) { this.issueDate = d; return this; }
        public Builder maturity(LocalDate d) { this.maturityDate = d; return this; }
        public Builder coupon(double rate) { this.couponRate = rate; return this; }
        public Builder frequency(Frequency f) { this.frequency = f; return this; }
        public Builder dayCount(DayCount dc) { this.dayCount = dc; return this; }
        public Builder paymentConvention(BusinessDayConvention c) { this.paymentConvention = c; return this; }
        public Builder calendar(BusinessCalendar c) { this.calendar = c; return this; }
        public Builder endOfMonth(boolean eom) { this.endOfMonth = eom; return this; }
        public Builder stub(StubType s) { this.stubType = s; return this; }
        public Builder face(double f) { this.faceValue = f; return this; }
        public Builder exCouponDays(int d) { this.exCouponDays = d; return this; }
        public Builder yieldConvention(YieldConvention y) { this.yieldConvention = y; return this; }
        public Builder steps(List<CouponStep> s) { this.couponSteps = s; return this; }
        public Builder amortization(List<Amortization> a) { this.amortization = a; return this; }

        public Bond build() {
            return new Bond(id, issueDate, maturityDate, couponRate, frequency, dayCount, paymentConvention,
                    calendar, endOfMonth, stubType, faceValue, exCouponDays, yieldConvention, couponSteps, amortization);
        }
    }
}
