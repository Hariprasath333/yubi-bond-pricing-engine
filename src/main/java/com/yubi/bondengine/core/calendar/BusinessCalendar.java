package com.yubi.bondengine.core.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Immutable holiday calendar. Holidays are supplied as data (never hardcoded in the engine),
 * so any market (NSE, RBI, US SIFMA, TARGET2) is supported by feeding its holiday list.
 */
public record BusinessCalendar(String name, Set<DayOfWeek> weekend, Set<LocalDate> holidays) {

    public static final BusinessCalendar WEEKENDS_ONLY =
            new BusinessCalendar("WEEKENDS_ONLY", EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), Set.of());

    /** No non-business days at all (used for unadjusted, Excel-style conventions). */
    public static final BusinessCalendar NONE =
            new BusinessCalendar("NONE", EnumSet.noneOf(DayOfWeek.class), Set.of());

    public BusinessCalendar {
        Objects.requireNonNull(name, "name");
        weekend = weekend.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(weekend));
        holidays = Set.copyOf(new TreeSet<>(holidays));
        if (weekend.size() == 7) {
            throw new IllegalArgumentException("calendar has no business days");
        }
    }

    public static BusinessCalendar withHolidays(String name, Set<LocalDate> holidays) {
        return new BusinessCalendar(name, EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), holidays);
    }

    public boolean isBusinessDay(LocalDate date) {
        return !weekend.contains(date.getDayOfWeek()) && !holidays.contains(date);
    }

    /** Moves forward by {@code n} business days (n >= 0). n == 0 rolls forward to a business day. */
    public LocalDate addBusinessDays(LocalDate date, int n) {
        if (n < 0) {
            throw new IllegalArgumentException("n must be >= 0");
        }
        LocalDate d = date;
        while (!isBusinessDay(d)) {
            d = d.plusDays(1);
        }
        for (int i = 0; i < n; i++) {
            d = d.plusDays(1);
            while (!isBusinessDay(d)) {
                d = d.plusDays(1);
            }
        }
        return d;
    }
}
