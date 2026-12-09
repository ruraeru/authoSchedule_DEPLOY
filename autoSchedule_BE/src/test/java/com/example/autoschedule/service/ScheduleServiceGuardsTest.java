package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Shift;
import com.example.autoschedule.entity.Worker;
import com.example.autoschedule.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScheduleServiceGuardsTest {

    static Schedule schedule(long id, String month, Shift.Status... statuses) {
        Schedule s = new Schedule();
        s.setId(id);
        s.setTargetYearMonth(month);
        for (Shift.Status st : statuses) {
            Shift shift = new Shift();
            shift.setStatus(st);
            s.getShifts().add(shift);
        }
        return s;
    }

    static Shift shiftOn(String date) {
        Shift s = new Shift();
        s.setWorkDate(LocalDate.parse(date));
        return s;
    }

    static ApiException thrown(Runnable r) {
        return (ApiException) catchThrowable(r);
    }

    static Throwable catchThrowable(Runnable r) {
        return org.assertj.core.api.Assertions.catchThrowable(r::run);
    }

    @Test
    void rejectsDatesOutsideTheMonth() {
        Schedule s = schedule(1, "2026-11");
        ScheduleService.requireInMonth(s, shiftOn("2026-11-30"));
        ScheduleService.requireInMonth(s, shiftOn("2026-11-01"));
        for (String d : List.of("2026-10-31", "2026-12-01", "2025-11-10")) {
            assertThat(thrown(() -> ScheduleService.requireInMonth(s, shiftOn(d))).getStatus())
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }
    }

    @Test
    void rejectsDayOffNamingPersonAndDate() {
        Worker w = new Worker();
        w.setName("김철수");
        w.getDaysOff().add(LocalDate.of(2026, 11, 3));
        ScheduleService.requireNotDayOff(w, LocalDate.of(2026, 11, 4));
        ApiException e = thrown(() -> ScheduleService.requireNotDayOff(w, LocalDate.of(2026, 11, 3)));
        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(e.getMessage()).isEqualTo("김철수님의 휴무 요청일입니다: 2026-11-03");
    }

    @Test
    void confirmRejectsTentativeShift() {
        Schedule s = schedule(1, "2026-11", Shift.Status.NORMAL, Shift.Status.TENTATIVE);
        assertThat(thrown(() -> ScheduleService.requireConfirmable(s, List.of())).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void confirmRejectsAnotherConfirmedScheduleSameMonth() {
        Schedule s = schedule(1, "2026-11", Shift.Status.NORMAL);
        assertThatThrownBy(() -> ScheduleService.requireConfirmable(s, List.of(schedule(2, "2026-11"))))
                .isInstanceOf(ApiException.class).hasMessageContaining("이미 확정");
        ScheduleService.requireConfirmable(s, List.of(schedule(1, "2026-11"))); // 자기 자신은 무시
        ScheduleService.requireConfirmable(s, List.of());
    }

    @Test
    void unknownPriorityIsBadRequest() {
        assertThat(ScheduleDto.toPriority(null)).isEqualTo(Schedule.Priority.FAIRNESS);
        assertThat(ScheduleDto.toPriority("COST")).isEqualTo(Schedule.Priority.COST_SAVING);
        assertThat(ScheduleDto.toPriority("FAIRNESS")).isEqualTo(Schedule.Priority.FAIRNESS);
        assertThat(thrown(() -> ScheduleDto.toPriority("bogus")).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
