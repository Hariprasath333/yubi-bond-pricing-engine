package com.yubi.bondengine.core;

import com.yubi.bondengine.core.calendar.BusinessCalendar;
import com.yubi.bondengine.core.calendar.BusinessDayConvention;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalendarTest {

    private static final BusinessCalendar CAL = BusinessCalendar.WEEKENDS_ONLY;

    @Test
    @DisplayName("Following / Modified Following / Preceding at a month end that falls on a weekend")
    void monthEndRolls() {
        LocalDate sat = LocalDate.of(2026, 1, 31); // Saturday
        assertEquals(LocalDate.of(2026, 2, 2), BusinessDayConvention.FOLLOWING.adjust(sat, CAL));
        assertEquals(LocalDate.of(2026, 1, 30), BusinessDayConvention.MODIFIED_FOLLOWING.adjust(sat, CAL));
        assertEquals(LocalDate.of(2026, 1, 30), BusinessDayConvention.PRECEDING.adjust(sat, CAL));
        assertEquals(sat, BusinessDayConvention.UNADJUSTED.adjust(sat, CAL));
        LocalDate sun = LocalDate.of(2026, 5, 31); // Sunday
        assertEquals(LocalDate.of(2026, 5, 29), BusinessDayConvention.MODIFIED_FOLLOWING.adjust(sun, CAL));
    }

    @Test
    @DisplayName("Modified Preceding rolls forward when preceding would change the month")
    void modifiedPreceding() {
        LocalDate sun = LocalDate.of(2026, 11, 1); // Sunday
        assertEquals(DayOfWeek.SUNDAY, sun.getDayOfWeek());
        assertEquals(LocalDate.of(2026, 11, 2), BusinessDayConvention.MODIFIED_PRECEDING.adjust(sun, CAL));
    }

    @Test
    @DisplayName("Holidays are honoured and every adjusted date is a business day")
    void holidays() {
        BusinessCalendar cal = BusinessCalendar.withHolidays("IN", Set.of(LocalDate.of(2027, 1, 26)));
        assertFalse(cal.isBusinessDay(LocalDate.of(2027, 1, 26)));
        assertEquals(LocalDate.of(2027, 1, 27), BusinessDayConvention.FOLLOWING.adjust(LocalDate.of(2027, 1, 26), cal));
        LocalDate d = LocalDate.of(2026, 1, 1);
        for (int i = 0; i < 800; i++, d = d.plusDays(1)) {
            for (BusinessDayConvention c : BusinessDayConvention.values()) {
                if (c != BusinessDayConvention.UNADJUSTED) {
                    assertTrue(cal.isBusinessDay(c.adjust(d, cal)), c + " " + d);
                }
            }
        }
    }

    @Test
    @DisplayName("T+n settlement skips weekends and holidays")
    void addBusinessDays() {
        BusinessCalendar cal = BusinessCalendar.withHolidays("IN", Set.of(LocalDate.of(2027, 1, 26)));
        // Friday 2027-01-22 + 2 business days skips the weekend and the Tuesday holiday
        assertEquals(LocalDate.of(2027, 1, 27), cal.addBusinessDays(LocalDate.of(2027, 1, 22), 2));
        assertThrows(IllegalArgumentException.class, () -> cal.addBusinessDays(LocalDate.of(2027, 1, 22), -1));
    }

    @Test
    @DisplayName("A calendar with no business days is rejected")
    void noBusinessDays() {
        assertThrows(IllegalArgumentException.class,
                () -> new BusinessCalendar("X", EnumSet.allOf(DayOfWeek.class), Set.of()));
    }
}
