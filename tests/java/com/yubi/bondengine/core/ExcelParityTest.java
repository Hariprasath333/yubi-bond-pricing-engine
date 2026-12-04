package com.yubi.bondengine.core;

import com.yubi.bondengine.TestBonds;
import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.YieldConvention;
import com.yubi.bondengine.core.pricing.BondPricer;
import com.yubi.bondengine.core.pricing.PricingResult;
import com.yubi.bondengine.core.pricing.Quote;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Exact numerical parity with the worked examples in Microsoft's documentation of the Excel
 * PRICE, YIELD, DURATION and MDURATION functions, plus a classic textbook value.
 * These are independent reference implementations, so matching them to 8+ significant digits
 * validates the day-count, schedule, fractional-period and yield conventions together.
 */
class ExcelParityTest {

    private final BondPricer pricer = new BondPricer();

    @Test
    @DisplayName("Excel PRICE(2008-02-15, 2017-11-15, 5.75%, 6.5%, 100, 2, basis 0) = 94.63436162")
    void excelPrice() {
        Bond b = TestBonds.excel("P", LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15), 0.0575,
                DayCount.THIRTY_360_US).build();
        PricingResult r = pricer.price(b, LocalDate.of(2008, 2, 15), Quote.yield(0.065));
        assertEquals(94.63436162, r.cleanPrice(), 5e-9);
    }

    @Test
    @DisplayName("Excel YIELD(2008-02-15, 2016-11-15, 5.75%, 95.04287, 100, 2, basis 0) = 6.5000%")
    void excelYield() {
        Bond b = TestBonds.excel("Y", LocalDate.of(2006, 11, 15), LocalDate.of(2016, 11, 15), 0.0575,
                DayCount.THIRTY_360_US).build();
        PricingResult r = pricer.price(b, LocalDate.of(2008, 2, 15), Quote.cleanPrice(95.04287));
        // The documented price is rounded to 5 dp, so the yield is exact only to ~1e-7.
        assertEquals(0.065, r.yieldToMaturity(), 1e-7);
    }

    @Test
    @DisplayName("Excel DURATION(2018-07-01, 2048-01-01, 8%, 9%, 2, basis 1) = 10.9191453")
    void excelDuration() {
        Bond b = TestBonds.excel("D", LocalDate.of(2017, 1, 1), LocalDate.of(2048, 1, 1), 0.08,
                DayCount.ACT_ACT_ICMA).yieldConvention(YieldConvention.COMPOUNDED).build();
        PricingResult r = pricer.price(b, LocalDate.of(2018, 7, 1), Quote.yield(0.09));
        assertEquals(10.9191453, r.macaulayDuration(), 5e-8);
    }

    @Test
    @DisplayName("Excel MDURATION(2008-01-01, 2016-01-01, 8%, 9%, 2, basis 1) = 5.73567")
    void excelModifiedDuration() {
        Bond b = TestBonds.excel("M", LocalDate.of(2007, 1, 1), LocalDate.of(2016, 1, 1), 0.08,
                DayCount.ACT_ACT_ICMA).yieldConvention(YieldConvention.COMPOUNDED).build();
        PricingResult r = pricer.price(b, LocalDate.of(2008, 1, 1), Quote.yield(0.09));
        assertEquals(5.73567, r.modifiedDuration(), 5e-6);
    }

    @Test
    @DisplayName("Textbook: 10-year 6% semi-annual bond at 8% yield = 86.4097 (Fabozzi)")
    void textbook() {
        Bond b = TestBonds.bullet("F", 0.06).issue(LocalDate.of(2020, 1, 15)).maturity(LocalDate.of(2030, 1, 15)).build();
        PricingResult r = pricer.price(b, LocalDate.of(2020, 1, 15), Quote.yield(0.08));
        assertEquals(86.4097, r.cleanPrice(), 5e-5);
        assertEquals(0.0, r.accruedInterest(), 0.0);
    }
}
