package com.example.autoschedule.service;

import com.example.autoschedule.dto.TemplateDto;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** 지난달 근무표 복사: 2026-11 의 첫 온전한 주(11/2~11/8)를 2026-12 에 반복한다. */
class TemplateServiceCopyPreviousMonthTest {

    /** 쓰기용 매장 조회(findLocked)는 요청 안에서만 된다: 헤더 없는 요청을 둔다 */
    @BeforeEach
    void request() {
        CurrentStoreTest.header(null);
    }

    @AfterEach
    void clearRequest() {
        org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
    }

    final StoreRepository stores = mock(StoreRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final ScheduleRepository schedules = mock(ScheduleRepository.class);
    final TemplateService service = new TemplateService(new CurrentStore(stores), mock(TemplateRepository.class), schedules, workers,
            mock(PartRepository.class), mock(WorkerAvailabilityRepository.class), JsonMapper.builder().build(),
            new ReportService(new CurrentStore(stores), schedules, workers));
    final Store store = new Store();

    TemplateServiceCopyPreviousMonthTest() {
        store.setId(7L);
        store.setScale(Store.Scale.UNDER_5);
        when(stores.findFirstWithLockByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(schedules.save(any(Schedule.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void repeatsTheFirstFullWeekOnMatchingWeekdaysSkippingRetiredAndDaysOff() {
        Worker a = worker(1L, "가");
        a.getDaysOff().add(LocalDate.of(2026, 12, 14));
        Worker retired = worker(2L, "퇴사");
        retired.setRetiredAt(LocalDate.of(2026, 11, 20));

        Schedule nov = new Schedule();
        nov.setId(3L);
        nov.setStore(store);
        nov.setTargetYearMonth("2026-11");
        nov.addShift(shift("a", a, "2026-11-02"));        // 첫 주 월요일: 패턴
        nov.addShift(shift("b", retired, "2026-11-03"));  // 첫 주 화요일, 퇴사자: 제외
        nov.addShift(shift("c", a, "2026-11-11"));        // 둘째 주 수요일: 패턴 아님
        when(schedules.findFirstByStoreIdAndTargetYearMonthOrderByStatusAscIdDesc(7L, "2026-11"))
                .thenReturn(Optional.of(nov));
        when(workers.findByStoreIdAndRetiredAtIsNullOrderById(7L)).thenReturn(List.of(a));
        when(workers.findByStoreIdOrderById(7L)).thenReturn(List.of(a, retired));

        service.copyPreviousMonth(1L, request("2026-12-01"));

        ArgumentCaptor<Schedule> saved = ArgumentCaptor.forClass(Schedule.class);
        verify(schedules).save(saved.capture());
        Schedule dec = saved.getValue();
        assertThat(dec.getTargetYearMonth()).isEqualTo("2026-12");
        assertThat(dec.getStatus()).isEqualTo(Schedule.Status.DRAFT);
        // 12월의 월요일은 7, 14, 21, 28. 14일은 휴무 요청일.
        assertThat(dec.getShifts()).allMatch(s -> s.getWorker() == a && s.getStartTime().equals(LocalTime.of(9, 0)));
        assertThat(dec.getShifts()).extracting(Shift::getWorkDate).containsExactlyInAnyOrder(
                LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 28));
        assertThat(dec.getAiComment()).contains("휴무 요청일이라 1건").contains("삭제된 구성원");
        assertThat(nov.getShifts()).hasSize(3);
    }

    @Test
    void noPreviousMonthScheduleIsAClearError() {
        when(schedules.findFirstByStoreIdAndTargetYearMonthOrderByStatusAscIdDesc(7L, "2026-11"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.copyPreviousMonth(1L, request("2026-12-01")))
                .isInstanceOf(ApiException.class).hasMessageContaining("지난달(2026-11) 근무표가 없습니다.");
        verify(schedules, never()).save(any());
        verify(schedules, never()).deleteAll(anyList());
    }

    @Test
    void emptyFirstWeekIsRejected() {
        Schedule nov = new Schedule();
        nov.setStore(store);
        nov.setTargetYearMonth("2026-11");
        nov.addShift(shift("c", worker(1L, "가"), "2026-11-11"));
        when(schedules.findFirstByStoreIdAndTargetYearMonthOrderByStatusAscIdDesc(7L, "2026-11"))
                .thenReturn(Optional.of(nov));

        assertThatThrownBy(() -> service.copyPreviousMonth(1L, request("2026-12-01")))
                .isInstanceOf(ApiException.class).hasMessageContaining("첫 주");
        verify(schedules, never()).save(any());
    }

    static TemplateDto.ApplyRequest request(String periodStart) {
        TemplateDto.ApplyRequest r = new TemplateDto.ApplyRequest();
        r.setPeriodStart(LocalDate.parse(periodStart));
        return r;
    }

    static Worker worker(Long id, String name) {
        Worker w = new Worker();
        w.setId(id);
        w.setName(name);
        w.setEmploymentType(Worker.EmploymentType.PART_TIME);
        w.setHourlyWage(10_000);
        return w;
    }

    static Shift shift(String id, Worker w, String date) {
        Shift s = new Shift();
        s.setId(id);
        s.setWorker(w);
        s.setWorkDate(LocalDate.parse(date));
        s.setStartTime(LocalTime.of(9, 0));
        s.setEndTime(LocalTime.of(12, 0));
        s.setBreakMinutes(0);
        s.setStatus(Shift.Status.NORMAL);
        return s;
    }
}
