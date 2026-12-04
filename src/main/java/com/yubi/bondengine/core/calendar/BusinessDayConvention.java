package com.yubi.bondengine.core.calendar;

import java.time.LocalDate;

/** ISDA business-day adjustment rules applied to payment dates. */
public enum BusinessDayConvention {
    UNADJUSTED,
    FOLLOWING,
    MODIFIED_FOLLOWING,
    PRECEDING,
    MODIFIED_PRECEDING;

    public LocalDate adjust(LocalDate date, BusinessCalendar cal) {
        return switch (this) {
            case UNADJUSTED -> date;
            case FOLLOWING -> following(date, cal);
            case PRECEDING -> preceding(date, cal);
            case MODIFIED_FOLLOWING -> {
                LocalDate f = following(date, cal);
                yield f.getMonth() == date.getMonth() ? f : preceding(date, cal);
            }
            case MODIFIED_PRECEDING -> {
                LocalDate p = preceding(date, cal);
                yield p.getMonth() == date.getMonth() ? p : following(date, cal);
            }
        };
    }

    private static LocalDate following(LocalDate d, BusinessCalendar cal) {
        LocalDate x = d;
        while (!cal.isBusinessDay(x)) {
            x = x.plusDays(1);
        }
        return x;
    }

    private static LocalDate preceding(LocalDate d, BusinessCalendar cal) {
        LocalDate x = d;
        while (!cal.isBusinessDay(x)) {
            x = x.minusDays(1);
        }
        return x;
    }
}
