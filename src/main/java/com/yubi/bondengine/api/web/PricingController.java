package com.yubi.bondengine.api.web;

import com.yubi.bondengine.api.dto.BondTermsDto;
import com.yubi.bondengine.api.dto.PricingDtos.AuditEntry;
import com.yubi.bondengine.api.dto.PricingDtos.BatchPriceRequest;
import com.yubi.bondengine.api.dto.PricingDtos.BatchPriceResponse;
import com.yubi.bondengine.api.dto.PricingDtos.PriceRequest;
import com.yubi.bondengine.api.dto.PricingDtos.StoredPriceRequest;
import com.yubi.bondengine.api.service.PricingService;
import com.yubi.bondengine.core.calendar.BusinessDayConvention;
import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.instrument.Frequency;
import com.yubi.bondengine.core.instrument.StubType;
import com.yubi.bondengine.core.instrument.YieldConvention;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Bond pricing")
public class PricingController {

    private final PricingService service;

    public PricingController(PricingService service) {
        this.service = service;
    }

    @Operation(summary = "Price one bond from a yield, clean/dirty price or z-spread; returns price, yield and risk")
    @PostMapping("/price")
    public PricingResult price(@Valid @RequestBody PriceRequest request) {
        return service.price(request);
    }

    @Operation(summary = "Price up to 100k bonds in parallel; per-item errors never fail the batch")
    @PostMapping("/price/batch")
    public BatchPriceResponse priceBatch(@Valid @RequestBody BatchPriceRequest request) {
        return service.priceBatch(request);
    }

    @Operation(summary = "Supported conventions and enum values")
    @GetMapping("/conventions")
    public Map<String, Object> conventions() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("dayCount", DayCount.values());
        m.put("paymentConvention", BusinessDayConvention.values());
        m.put("frequency", Arrays.stream(Frequency.values()).map(Frequency::perYear).toList());
        m.put("stub", StubType.values());
        m.put("yieldConvention", YieldConvention.values());
        m.put("quoteType", Quote.Type.values());
        return m;
    }

    @Operation(summary = "Register a bond in the bond master")
    @PostMapping("/bonds")
    public ResponseEntity<BondTermsDto> register(@Valid @RequestBody BondTermsDto terms) {
        BondTermsDto saved = service.register(terms);
        return ResponseEntity.status(HttpStatus.CREATED).location(URI.create("/api/v1/bonds/" + saved.id())).body(saved);
    }

    @GetMapping("/bonds/{id}")
    public BondTermsDto get(@PathVariable String id) {
        return service.get(id);
    }

    @Operation(summary = "Bonds maturing before a date (indexed SQL query)")
    @GetMapping("/bonds")
    public List<BondTermsDto> maturingBefore(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate maturingBefore,
            @RequestParam(defaultValue = "100") int limit) {
        return service.maturingBefore(maturingBefore, limit);
    }

    @Operation(summary = "Price a stored bond; every call is written to the audit trail")
    @PostMapping("/bonds/{id}/price")
    public PricingResult priceStored(@PathVariable String id, @Valid @RequestBody StoredPriceRequest request) {
        return service.priceStored(id, request);
    }

    @GetMapping("/bonds/{id}/audit")
    public List<AuditEntry> audit(@PathVariable String id, @RequestParam(defaultValue = "20") int limit) {
        return service.auditTrail(id, limit);
    }
}
