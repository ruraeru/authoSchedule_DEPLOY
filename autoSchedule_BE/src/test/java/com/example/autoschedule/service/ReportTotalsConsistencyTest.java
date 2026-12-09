package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.dto.ScheduleReportDto;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 2027-01 은 금요일에 시작한다. 12/28(월)~1/3(일) 주는 월요일이 12월이라 12월에 귀속되지만, 1/1~1/3 가산수당 판정에는 12월 근무가 필요하다. */
class ReportTotalsConsistencyTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final ScheduleRepository schedules = mock(ScheduleRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final ReportService report = new ReportService(new CurrentStore(stores), schedules, workers);
    final ScheduleService service = new ScheduleService(new CurrentStore(stores), schedules, mock(ShiftRepository.class), workers,
            mock(PartRepository.class), mock(WorkerAvailabilityRepository.class), report);

    Store store = new Store();
    Worker part = worker(1L, "알바", Worker.EmploymentType.PART_TIME, 10_000);
    Worker full = worker(2L, "직원", Worker.EmploymentType.FULL_TIME, 12_000);
    Worker lowPaid = worker(3L, "저시급", Worker.EmploymentType.PART_TIME, 10_500);

    static Worker worker(long id, String name, Worker.EmploymentType type, int wage) {
        Worker w = new Worker();
        w.setId(id);
        w.setName(name);
        w.setEmploymentType(type);
        w.setHourlyWage(wage);
        return w;
    }

    static Shift shift(String id, Worker w, String date, int startHour, int endHour, int brk) {
        Shift s = new Shift();
        s.setId(id);
        s.setWorker(w);
        s.setWorkDate(LocalDate.parse(date));
        s.setStartTime(LocalTime.of(startHour, 0));
        s.setEndTime(LocalTime.of(endHour, 0));
        s.setBreakMinutes(brk);
        s.setStatus(Shift.Status.NORMAL);
        return s;
    }

    Schedule schedule(long id, String month, Shift... shifts) {
        Schedule s = new Schedule();
        s.setId(id);
        s.setStore(store);
        s.setTargetYearMonth(month);
        s.setStatus(Schedule.Status.DRAFT);
        s.setGenerationType(Schedule.GenerationType.AI);
        for (Shift x : shifts) s.addShift(x);
        return s;
    }

    void arrange(Schedule jan, Schedule dec) {
        store.setId(7L);
        store.setScale(Store.Scale.OVER_5);
        store.setMinimumWage(10_320);
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(schedules.findByIdAndStoreId(jan.getId(), 7L)).thenReturn(Optional.of(jan));
        when(schedules.findByStoreIdAndTargetYearMonth(7L, "2026-12")).thenReturn(dec == null ? List.of() : List.of(dec));
        when(schedules.findByStoreIdAndTargetYearMonth(7L, "2027-02")).thenReturn(List.of());
        when(workers.findByStoreIdOrderById(7L)).thenReturn(List.of(part, full, lowPaid));
    }

    Schedule fixture() {
        Schedule dec = schedule(1L, "2026-12",
                shift("d1", full, "2026-12-28", 8, 19, 60), shift("d2", full, "2026-12-29", 8, 19, 60),
                shift("d3", full, "2026-12-30", 8, 19, 60), shift("d4", full, "2026-12-31", 8, 19, 60));
        Schedule jan = schedule(2L, "2027-01",
                shift("j1", full, "2027-01-01", 9, 18, 60), shift("j2", full, "2027-01-02", 9, 18, 60),
                shift("j3", part, "2027-01-01", 9, 13, 0), shift("j4", part, "2027-01-02", 9, 13, 0),
                shift("j5", part, "2027-01-04", 9, 13, 0), shift("j6", part, "2027-01-05", 9, 13, 0),
                shift("j7", part, "2027-01-06", 9, 13, 0), shift("j8", part, "2027-01-07", 9, 13, 0),
                shift("j9", part, "2027-01-08", 9, 13, 0));
        arrange(jan, dec);
        return jan;
    }

    @Test
    void scheduleResponseTotalsEqualReportTotals() {
        fixture();

        ScheduleDto.Response res = service.get(1L, 2L);
        ScheduleReportDto.Summary rep = report.report(1L, 2L).getSummary();

        ScheduleDto.Totals t = res.getTotals();
        assertThat(t.getTotalWorkHours()).isEqualTo(rep.getTotalWorkHours());
        assertThat(t.getTotalLaborCost()).isEqualTo(rep.getTotalLaborCost());
        assertThat(t.getWeeklyHolidayPay()).isEqualTo(rep.getWeeklyHolidayPay());
        assertThat(t.getHolidayPayTargetCount()).isEqualTo(rep.getHolidayPayTargetCount());

        // 알바: 1월 4~8일 주 20시간만 1월 주휴. 12/28 주는 12월 귀속. 직원: 1/2 근무는 12월 근무로 40시간을 채운 뒤라 전부 연장.
        assertThat(rep.getTotalWorkHours()).isEqualTo(44.0);
        assertThat(rep.getWeeklyHolidayPay()).isEqualTo(40_000);
        assertThat(rep.getHolidayPayTargetCount()).isEqualTo(1);
        assertThat(rep.getOvertimePremium()).isEqualTo(48_000);
        assertThat(rep.getTotalLaborCost()).isEqualTo(10_000 * 28 + 12_000 * 16 + 40_000 + 48_000);
    }

    @Test
    void storedColumnsComeFromTheSameCalculation() {
        Schedule jan = fixture();

        report.refresh(store, jan);

        ScheduleReportDto.Summary rep = report.report(1L, 2L).getSummary();
        assertThat(jan.getExpectedLaborCost()).isEqualTo((int) rep.getTotalLaborCost());
        assertThat(jan.getTotalWorkHours()).isEqualTo((int) Math.round(rep.getTotalWorkHours()));
        assertThat(jan.getHolidayPayTargetCount()).isEqualTo(rep.getHolidayPayTargetCount());
    }

    @Test
    void listResponsesUseTheSameNumbersAsTheReport() {
        Schedule jan = fixture();
        Schedule dec = schedules.findByStoreIdAndTargetYearMonth(7L, "2026-12").get(0);
        when(schedules.findByStoreIdOrderByTargetYearMonthDesc(7L)).thenReturn(List.of(jan, dec));

        ScheduleDto.Response fromList = service.list(1L).get(0);

        assertThat(fromList.getId()).isEqualTo(2L);
        assertThat(fromList.getTotals().getTotalLaborCost()).isEqualTo(report.report(1L, 2L).getSummary().getTotalLaborCost());
    }

    @Test
    void reportShowsLegalMinimumWageForThatMonthAndWhoIsBelowIt() {
        fixture();

        ScheduleReportDto.Response r = report.report(1L, 2L);

        assertThat(r.getMinimumWage()).isEqualTo(10_700);
        assertThat(r.getBelowMinimumWage()).extracting(ScheduleReportDto.BelowMinimum::getWorkerId, ScheduleReportDto.BelowMinimum::getHourlyWage)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1L, 10_000), org.assertj.core.groups.Tuple.tuple(3L, 10_500));
        assertThat(r.getBelowMinimumWage().get(0).getName()).isEqualTo("알바");
    }

    @Test
    void reportForA2026MonthUsesThe2026Minimum() {
        Schedule nov = schedule(5L, "2026-11");
        store.setId(7L);
        store.setScale(Store.Scale.UNDER_5);
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(schedules.findByIdAndStoreId(5L, 7L)).thenReturn(Optional.of(nov));
        when(schedules.findByStoreIdAndTargetYearMonth(eq(7L), anyString())).thenReturn(List.of());
        when(workers.findByStoreIdOrderById(7L)).thenReturn(List.of(part, lowPaid));

        ScheduleReportDto.Response r = report.report(1L, 5L);

        assertThat(r.getMinimumWage()).isEqualTo(10_320);
        assertThat(r.getBelowMinimumWage()).extracting(ScheduleReportDto.BelowMinimum::getWorkerId).containsExactly(1L);
    }
}
