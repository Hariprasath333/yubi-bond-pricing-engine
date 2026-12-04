package com.yubi.bondengine.api.dto;

import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import com.yubi.bondengine.core.pricing.ZeroCurve;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** Request/response records for the pricing API. */
public final class PricingDtos {

    private PricingDtos() {
    }

    @Schema(description = "YIELD as decimal, CLEAN_PRICE/DIRTY_PRICE per 100 of outstanding notional, Z_SPREAD in bp")
    public record QuoteDto(@NotNull Quote.Type type, @NotNull Double value) {
        public Quote toQuote() {
            return new Quote(type, value);
        }
    }

    public record PillarDto(@NotNull Double tenorYears, @NotNull Double zeroRate) {
    }

    @Schema(description = "Zero curve: continuously-compounded zero rates by tenor (ACT/365F years)")
    public record CurveDto(@NotEmpty @Size(max = 200) List<@Valid PillarDto> pillars) {
        public ZeroCurve toCurve() {
            double[] t = new double[pillars.size()];
            double[] r = new double[pillars.size()];
            for (int i = 0; i < t.length; i++) {
                t[i] = pillars.get(i).tenorYears();
                r[i] = pillars.get(i).zeroRate();
            }
            return new ZeroCurve(t, r);
        }
    }

    public record PriceRequest(
            @NotNull @Valid BondTermsDto bond,
            @NotNull LocalDate settlementDate,
            @NotNull @Valid QuoteDto quote,
            @Valid CurveDto curve,
            boolean includeCashFlows) {
    }

    /** Price a bond already stored in the bond master. */
    public record StoredPriceRequest(
            @NotNull LocalDate settlementDate,
            @NotNull @Valid QuoteDto quote,
            @Valid CurveDto curve,
            boolean includeCashFlows) {
    }

    public record BatchPriceRequest(@NotEmpty @Size(max = 100_000) List<@Valid PriceRequest> requests) {
    }

    public record BatchItem(int index, String bondId, PricingResult result, String error) {
    }

    public record BatchPriceResponse(int count, int succeeded, int failed, long elapsedMicros, List<BatchItem> results) {
    }

    public record AuditEntry(long id, String bondId, LocalDate settlementDate, String quoteType, double quoteValue,
                             double cleanPrice, double yieldToMaturity, OffsetDateTime pricedAt) {
    }
}
