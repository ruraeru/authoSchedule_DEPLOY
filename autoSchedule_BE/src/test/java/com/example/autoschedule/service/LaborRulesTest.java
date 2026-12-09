package com.example.autoschedule.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;

class LaborRulesTest {

    @Test
    void minimumWageChangesOnEffectiveDate() {
        assertThat(LaborRules.on(LocalDate.of(2026, 1, 1)).minimumWage()).isEqualTo(10_320);
        assertThat(LaborRules.on(LocalDate.of(2026, 12, 31)).minimumWage()).isEqualTo(10_320);
        assertThat(LaborRules.on(LocalDate.of(2027, 1, 1)).minimumWage()).isEqualTo(10_700);
        assertThat(LaborRules.forMonth(YearMonth.of(2027, 1)).minimumWage()).isEqualTo(10_700);
    }

    @Test
    void datesBeforeTheFirstRowUseTheFirstRow() {
        assertThat(LaborRules.on(LocalDate.of(2020, 5, 1)).minimumWage()).isEqualTo(10_320);
    }

    @Test
    void holdsTheStatutoryConstantsInMinutes() {
        LaborRules r = LaborRules.forMonth(YearMonth.of(2026, 11));
        assertThat(r.weeklyHolidayMinMinutes()).isEqualTo(15 * 60);
        assertThat(r.premiumRate()).isEqualTo(0.5);
        assertThat(r.nightStartMin()).isEqualTo(22 * 60);
        assertThat(r.nightEndMin()).isEqualTo(6 * 60);
        assertThat(r.dailyRegularMin()).isEqualTo(8 * 60);
        assertThat(r.weeklyRegularMin()).isEqualTo(40 * 60);
        assertThat(r.minorDailyMaxMin()).isEqualTo(7 * 60);
        assertThat(r.minorWeeklyMaxMin()).isEqualTo(35 * 60);
    }
}
