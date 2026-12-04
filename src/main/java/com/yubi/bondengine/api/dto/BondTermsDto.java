package com.yubi.bondengine.api.dto;

import com.yubi.bondengine.core.calendar.BusinessCalendar;
import com.yubi.bondengine.core.calendar.BusinessDayConvention;
import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.instrument.Amortization;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.CouponStep;
import com.yubi.bondengine.core.instrument.Frequency;
import com.yubi.bondengine.core.instrument.StubType;
import com.yubi.bondengine.core.instrument.YieldConvention;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;

/** Term sheet as accepted over HTTP. Optional fields fall back to market-standard defaults. */
@Schema(description = "Bond term sheet. Rates are decimals: 0.0725 = 7.25%")
public record BondTermsDto(
        @NotBlank @Size(max = 64) String id,
        @NotNull LocalDate issueDate,
        @NotNull LocalDate maturityDate,
        @NotNull @DecimalMin("0") @DecimalMax("1") Double couponRate,
        @Schema(description = "Coupons per year: 1, 2, 4 or 12", example = "2") @NotNull Integer frequency,
        @NotNull DayCount dayCount,
        BusinessDayConvention paymentConvention,
        Boolean endOfMonth,
        StubType stub,
        @Positive Double faceValue,
        @Min(0) @Max(31) Integer exCouponDays,
        YieldConvention yieldConvention,
        @Schema(description = "Holiday dates for payment adjustment; weekends are always non-business days")
        List<LocalDate> holidays,
        List<@Valid StepDto> couponSteps,
        List<@Valid AmortizationDto> amortization) {

    public record StepDto(@NotNull LocalDate effectiveFrom, @NotNull @DecimalMin("0") @DecimalMax("1") Double rate) {
    }

    public record AmortizationDto(@NotNull LocalDate date, @NotNull @Positive Double amount) {
    }

    /** Maps to the immutable domain object; domain validation (e.g. maturity after issue) runs here. */
    public Bond toBond() {
        BusinessCalendar calendar = holidays == null || holidays.isEmpty()
                ? BusinessCalendar.WEEKENDS_ONLY
                : BusinessCalendar.withHolidays("CUSTOM", new HashSet<>(holidays));
        return Bond.builder(id)
                .issue(issueDate)
                .maturity(maturityDate)
                .coupon(couponRate)
                .frequency(Frequency.ofPerYear(frequency))
                .dayCount(dayCount)
                .paymentConvention(paymentConvention == null ? BusinessDayConvention.FOLLOWING : paymentConvention)
                .calendar(calendar)
                .endOfMonth(endOfMonth == null || endOfMonth)
                .stub(stub == null ? StubType.SHORT_FIRST : stub)
                .face(faceValue == null ? 100.0 : faceValue)
                .exCouponDays(exCouponDays == null ? 0 : exCouponDays)
                .yieldConvention(yieldConvention == null ? YieldConvention.COMPOUNDED : yieldConvention)
                .steps(couponSteps == null ? List.of()
                        : couponSteps.stream().map(s -> new CouponStep(s.effectiveFrom(), s.rate())).toList())
                .amortization(amortization == null ? List.of()
                        : amortization.stream().map(a -> new Amortization(a.date(), a.amount())).toList())
                .build();
    }
}
