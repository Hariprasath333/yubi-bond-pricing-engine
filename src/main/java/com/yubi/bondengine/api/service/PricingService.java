package com.yubi.bondengine.api.service;

import com.yubi.bondengine.api.dto.BondTermsDto;
import com.yubi.bondengine.api.dto.PricingDtos.AuditEntry;
import com.yubi.bondengine.api.dto.PricingDtos.BatchItem;
import com.yubi.bondengine.api.dto.PricingDtos.BatchPriceRequest;
import com.yubi.bondengine.api.dto.PricingDtos.BatchPriceResponse;
import com.yubi.bondengine.api.dto.PricingDtos.PriceRequest;
import com.yubi.bondengine.api.dto.PricingDtos.StoredPriceRequest;
import com.yubi.bondengine.api.persistence.BondRepository;
import com.yubi.bondengine.batch.BatchPricer;
import com.yubi.bondengine.core.pricing.BondPricer;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import com.yubi.bondengine.core.pricing.ZeroCurve;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Application service: maps DTOs to the domain, calls the engine, records the audit trail. */
@Service
public class PricingService {

    private final BondPricer pricer;
    private final BatchPricer batchPricer;
    private final BondRepository repository;

    public PricingService(BondPricer pricer, BatchPricer batchPricer, BondRepository repository) {
        this.pricer = pricer;
        this.batchPricer = batchPricer;
        this.repository = repository;
    }

    public PricingResult price(PriceRequest req) {
        ZeroCurve curve = req.curve() == null ? null : req.curve().toCurve();
        return pricer.price(req.bond().toBond(), req.settlementDate(), req.quote().toQuote(), curve, req.includeCashFlows());
    }

    public BatchPriceResponse priceBatch(BatchPriceRequest batch) {
        long t0 = System.nanoTime();
        List<BatchPricer.Request> domain = new ArrayList<>(batch.requests().size());
        List<String> mappingErrors = new ArrayList<>(batch.requests().size());
        for (PriceRequest r : batch.requests()) {
            try {
                ZeroCurve curve = r.curve() == null ? null : r.curve().toCurve();
                domain.add(new BatchPricer.Request(r.bond().toBond(), r.settlementDate(), r.quote().toQuote(),
                        curve, r.includeCashFlows()));
                mappingErrors.add(null);
            } catch (IllegalArgumentException e) {
                domain.add(null);
                mappingErrors.add(e.getMessage());
            }
        }
        List<BatchPricer.Request> valid = domain.stream().filter(java.util.Objects::nonNull).toList();
        List<BatchPricer.Outcome> outcomes = batchPricer.priceAll(valid);

        List<BatchItem> items = new ArrayList<>(domain.size());
        int next = 0;
        int ok = 0;
        for (int i = 0; i < domain.size(); i++) {
            if (domain.get(i) == null) {
                items.add(new BatchItem(i, batch.requests().get(i).bond().id(), null, mappingErrors.get(i)));
            } else {
                BatchPricer.Outcome o = outcomes.get(next++);
                items.add(new BatchItem(i, o.bondId(), o.result(), o.error()));
                if (o.success()) {
                    ok++;
                }
            }
        }
        long micros = (System.nanoTime() - t0) / 1_000;
        return new BatchPriceResponse(items.size(), ok, items.size() - ok, micros, items);
    }

    @Transactional
    public BondTermsDto register(BondTermsDto terms) {
        terms.toBond(); // full domain validation before anything is persisted
        repository.insert(terms);
        return terms;
    }

    public BondTermsDto get(String id) {
        return repository.findById(id).orElseThrow(() -> new BondNotFoundException(id));
    }

    public List<BondTermsDto> maturingBefore(LocalDate date, int limit) {
        return repository.findMaturingBefore(date, clamp(limit));
    }

    @Transactional
    public PricingResult priceStored(String id, StoredPriceRequest req) {
        BondTermsDto terms = get(id);
        Quote quote = req.quote().toQuote();
        ZeroCurve curve = req.curve() == null ? null : req.curve().toCurve();
        PricingResult r = pricer.price(terms.toBond(), req.settlementDate(), quote, curve, req.includeCashFlows());
        repository.audit(id, quote, r);
        return r;
    }

    public List<AuditEntry> auditTrail(String id, int limit) {
        get(id);
        return repository.auditTrail(id, clamp(limit));
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(limit, 500));
    }
}
