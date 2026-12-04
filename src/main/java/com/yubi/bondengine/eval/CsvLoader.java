package com.yubi.bondengine.eval;

import com.yubi.bondengine.batch.BatchPricer;
import com.yubi.bondengine.core.calendar.BusinessCalendar;
import com.yubi.bondengine.core.calendar.BusinessDayConvention;
import com.yubi.bondengine.core.daycount.DayCount;
import com.yubi.bondengine.core.instrument.Amortization;
import com.yubi.bondengine.core.instrument.Bond;
import com.yubi.bondengine.core.instrument.CouponStep;
import com.yubi.bondengine.core.instrument.Frequency;
import com.yubi.bondengine.core.instrument.StubType;
import com.yubi.bondengine.core.instrument.YieldConvention;
import com.yubi.bondengine.core.pricing.Quote;
import com.yubi.bondengine.core.pricing.ZeroCurve;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads the evaluation data files. The format is documented in README.md; any out-of-sample file
 * with the same header can be priced. Rows that fail validation are reported, not silently dropped.
 */
public final class CsvLoader {

    public record Row(int line, BatchPricer.Request request, String error) {
    }

    private CsvLoader() {
    }

    public static ZeroCurve loadCurve(Path path) throws IOException {
        List<Map<String, String>> rows = read(path);
        double[] t = new double[rows.size()];
        double[] r = new double[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            t[i] = Double.parseDouble(req(rows.get(i), "tenor_years"));
            r[i] = Double.parseDouble(req(rows.get(i), "zero_rate"));
        }
        return new ZeroCurve(t, r);
    }

    public static Set<LocalDate> loadHolidays(Path path) throws IOException {
        Set<LocalDate> out = new HashSet<>();
        for (Map<String, String> row : read(path)) {
            out.add(LocalDate.parse(req(row, "date")));
        }
        return out;
    }

    public static List<Row> loadBonds(Path path, ZeroCurve curve, BusinessCalendar holidayCalendar) throws IOException {
        List<Map<String, String>> rows = read(path);
        List<Row> out = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            int line = i + 2; // header is line 1
            try {
                out.add(new Row(line, parseRequest(rows.get(i), curve, holidayCalendar), null));
            } catch (RuntimeException e) {
                out.add(new Row(line, null, e.getMessage()));
            }
        }
        return out;
    }

    static BatchPricer.Request parseRequest(Map<String, String> row, ZeroCurve curve, BusinessCalendar holidays) {
        Bond bond = Bond.builder(req(row, "id"))
                .issue(LocalDate.parse(req(row, "issue_date")))
                .maturity(LocalDate.parse(req(row, "maturity_date")))
                .coupon(Double.parseDouble(req(row, "coupon_rate")))
                .frequency(Frequency.ofPerYear(Integer.parseInt(req(row, "frequency"))))
                .dayCount(DayCount.valueOf(norm(req(row, "day_count"))))
                .paymentConvention(BusinessDayConvention.valueOf(norm(opt(row, "payment_convention", "FOLLOWING"))))
                .calendar(calendar(opt(row, "calendar", "WEEKENDS_ONLY"), holidays))
                .endOfMonth(Boolean.parseBoolean(opt(row, "eom", "true")))
                .stub(StubType.valueOf(norm(opt(row, "stub", "SHORT_FIRST"))))
                .face(Double.parseDouble(opt(row, "face", "100")))
                .exCouponDays(Integer.parseInt(opt(row, "ex_coupon_days", "0")))
                .yieldConvention(YieldConvention.valueOf(norm(opt(row, "yield_convention", "COMPOUNDED"))))
                .steps(parseSteps(opt(row, "coupon_steps", "")))
                .amortization(parseAmortization(opt(row, "amortization", "")))
                .build();
        Quote quote = new Quote(Quote.Type.valueOf(norm(req(row, "quote_type"))), Double.parseDouble(req(row, "quote_value")));
        return new BatchPricer.Request(bond, LocalDate.parse(req(row, "settlement_date")), quote, curve, false);
    }

    private static BusinessCalendar calendar(String name, BusinessCalendar holidays) {
        return switch (norm(name)) {
            case "WEEKENDS_ONLY" -> BusinessCalendar.WEEKENDS_ONLY;
            case "NONE" -> BusinessCalendar.NONE;
            case "HOLIDAYS" -> holidays;
            default -> throw new IllegalArgumentException("unknown calendar " + name);
        };
    }

    static List<CouponStep> parseSteps(String s) {
        List<CouponStep> out = new ArrayList<>();
        for (String part : splitList(s)) {
            String[] kv = part.split(":");
            out.add(new CouponStep(LocalDate.parse(kv[0].trim()), Double.parseDouble(kv[1].trim())));
        }
        return out;
    }

    static List<Amortization> parseAmortization(String s) {
        List<Amortization> out = new ArrayList<>();
        for (String part : splitList(s)) {
            String[] kv = part.split(":");
            out.add(new Amortization(LocalDate.parse(kv[0].trim()), Double.parseDouble(kv[1].trim())));
        }
        return out;
    }

    private static List<String> splitList(String s) {
        List<String> out = new ArrayList<>();
        if (s == null || s.isBlank()) {
            return out;
        }
        for (String p : s.split("\\|")) {
            if (!p.isBlank()) {
                out.add(p);
            }
        }
        return out;
    }

    private static List<Map<String, String>> read(Path path) throws IOException {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        List<Map<String, String>> out = new ArrayList<>();
        if (lines.isEmpty()) {
            return out;
        }
        String[] header = lines.get(0).replace("﻿", "").split(",", -1);
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] cells = line.split(",", -1);
            Map<String, String> row = new HashMap<>();
            for (int c = 0; c < header.length; c++) {
                row.put(header[c].trim().toLowerCase(Locale.ROOT), c < cells.length ? cells[c].trim() : "");
            }
            out.add(row);
        }
        return out;
    }

    private static String req(Map<String, String> row, String key) {
        String v = row.get(key);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException("missing required column '" + key + "'");
        }
        return v;
    }

    private static String opt(Map<String, String> row, String key, String def) {
        String v = row.get(key);
        return v == null || v.isBlank() ? def : v;
    }

    private static String norm(String s) {
        return s.trim().toUpperCase(Locale.ROOT).replace('/', '_').replace('-', '_').replace(' ', '_');
    }
}
