package com.example.autoschedule.service;

import com.example.autoschedule.exception.ApiException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StaffServiceDaysOffTest {

    @Test
    void missingFieldIsEmpty() {
        assertThat(StaffService.parseDaysOff(null)).isEmpty();
    }

    @Test
    void dedupesAndParses() {
        assertThat(StaffService.parseDaysOff(List.of("2026-12-24", "2026-12-01", "2026-12-24")))
                .containsExactlyInAnyOrder(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 24));
    }

    @Test
    void rejectsBadDates() {
        for (String bad : new String[]{"2026-2-3", "2026-02-31", "abc", ""}) {
            assertThatThrownBy(() -> StaffService.parseDaysOff(List.of(bad))).isInstanceOf(ApiException.class);
        }
        assertThatThrownBy(() -> StaffService.parseDaysOff(Arrays.asList("2026-12-01", null))).isInstanceOf(ApiException.class);
    }
}
