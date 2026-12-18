package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleReportDto;
import com.example.autoschedule.dto.ScheduleReportDto.WorkerRow;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static com.example.autoschedule.service.ReportTotalsConsistencyTest.shift;
import static com.example.autoschedule.service.ReportTotalsConsistencyTest.worker;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 급여 내보내기: 리포트의 사람별 줄(workers)은 합계(summary)와 같은 계산에서 나오고, 더하면 합계와 같다. 2027-01 은 금요일에 시작한다. */
class ReportPayrollRowsTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final ScheduleRepository schedules = mock(ScheduleRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final ReportService report = new ReportService(new CurrentStore(stores), schedules, workers);

    Store store = new Store();
    Worker over = worker(1L, "주휴 알바", Worker.EmploymentType.PART_TIME, 10_000);
    Worker under = worker(2L, "단시간 알바", Worker.EmploymentType.PART_TIME, 11_000);
    Worker full = worker(3L, "직원", Worker.EmploymentType.FULL_TIME, 12_000);
    Worker minor = worker(4L, "청소년", Worker.EmploymentType.PART_TIME, 10_700);
    Worker retired = worker(5L, "퇴사자", Worker.EmploymentType.PART_TIME, 10_700);
    Worker idle = worker(6L, "근무 없음", Worker.EmploymentType.PART_TIME, 10_700);

    Schedule schedule(long id, String month, Shift... shifts) {
        Schedule s = new Schedule();
        s.setId(id);
        s.setStore(store);
        s.setTargetYearMonth(month);
        s.setStatus(Schedule.Status.DRAFT);
        s.setGenerationType(Schedule.GenerationType.MANUAL);
        for (Shift x : shifts) s.addShift(x);
        return s;
    }

    ScheduleReportDto.Response january(Store.Scale scale) {
        minor.setMinor(true);
        retired.setRetiredAt(LocalDate.parse("2027-01-10"));
        store.setId(7L);
        store.setScale(scale);
        Shift leave = shift("l1", full, "2027-01-11", 9, 18, 60);
        leave.setStatus(Shift.Status.ANNUAL_LEAVE);
        Schedule dec = schedule(1L, "2026-12",
                shift("d1", full, "2026-12-28", 9, 18, 60), shift("d2", full, "2026-12-29", 9, 18, 60));
        Schedule jan = schedule(2L, "2027-01",
                // 1/1~1/3 토막 주(12월 귀속) + 1/4 주 20시간(주휴)
                shift("a0", over, "2027-01-01", 9, 13, 0), shift("a1", over, "2027-01-04", 9, 13, 0),
                shift("a2", over, "2027-01-05", 9, 13, 0), shift("a3", over, "2027-01-06", 9, 13, 0),
                shift("a4", over, "2027-01-07", 9, 13, 0), shift("a5", over, "2027-01-08", 9, 13, 0),
                // 주 8시간: 주휴 없음
                shift("b1", under, "2027-01-05", 9, 13, 0), shift("b2", under, "2027-01-06", 9, 13, 0),
                // 주 40시간 + 토요일 8시간(연장), 다음 주 연차 하루
                shift("c1", full, "2027-01-04", 9, 18, 60), shift("c2", full, "2027-01-05", 9, 18, 60),
                shift("c3", full, "2027-01-06", 9, 18, 60), shift("c4", full, "2027-01-07", 9, 18, 60),
                shift("c5", full, "2027-01-08", 9, 18, 60), shift("c6", full, "2027-01-09", 9, 18, 60), leave,
                // 18~23시: 야간 1시간
                shift("m1", minor, "2027-01-12", 18, 23, 0),
                shift("r1", retired, "2027-01-04", 9, 12, 0));
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(schedules.findByIdAndStoreId(2L, 7L)).thenReturn(Optional.of(jan));
        when(schedules.findByStoreIdAndTargetYearMonth(7L, "2026-12")).thenReturn(List.of(dec));
        when(workers.findByStoreIdOrderById(7L)).thenReturn(List.of(over, under, full, minor, retired, idle));
        return report.report(1L, 2L);
    }

    static WorkerRow row(ScheduleReportDto.Response r, long workerId) {
        return r.getWorkers().stream().filter(w -> w.getWorkerId() == workerId).findFirst().orElseThrow();
    }

    @Test
    void rowsSumExactlyToTheSummary() {
        ScheduleReportDto.Response r = january(Store.Scale.OVER_5);
        ScheduleReportDto.Summary s = r.getSummary();
        List<WorkerRow> rows = r.getWorkers();

        assertThat(rows.stream().mapToLong(WorkerRow::getBasePay).sum()).isEqualTo(s.getBasePay());
        assertThat(rows.stream().mapToLong(WorkerRow::getWeeklyHolidayPay).sum()).isEqualTo(s.getWeeklyHolidayPay());
        assertThat(rows.stream().mapToLong(WorkerRow::getOvertimePremium).sum()).isEqualTo(s.getOvertimePremium());
        assertThat(rows.stream().mapToLong(WorkerRow::getNightPremium).sum()).isEqualTo(s.getNightPremium());
        assertThat(rows.stream().mapToLong(WorkerRow::getTotalPay).sum()).isEqualTo(s.getTotalLaborCost());
        assertThat(rows.stream().mapToDouble(WorkerRow::getWorkHours).sum()).isEqualTo(s.getTotalWorkHours());
        assertThat(rows).allSatisfy(w -> assertThat(w.getTotalPay())
                .isEqualTo(w.getBasePay() + w.getWeeklyHolidayPay() + w.getOvertimePremium() + w.getNightPremium()));
        // 합계가 0 으로 맞는 것이 아님을 확인
        assertThat(s.getTotalLaborCost()).isEqualTo(240_000 + 40_000 + 88_000 + 672_000 + 96_000 + 48_000 + 53_500 + 5_350 + 32_100);
    }

    @Test
    void eachRowCarriesWageDaysHoursAndItsOwnPay() {
        ScheduleReportDto.Response r = january(Store.Scale.OVER_5);

        assertThat(r.getWorkers()).extracting(WorkerRow::getWorkerId).containsExactly(1L, 2L, 3L, 4L, 5L); // 근무 없는 사람은 빠지고 퇴사자는 남는다

        WorkerRow a = row(r, 1L);
        assertThat(a.getHourlyWage()).isEqualTo(10_000);
        assertThat(a.getWorkDays()).isEqualTo(6); // 1/1, 1/4~1/8. 1/1 은 주휴는 12월 귀속이어도 1월 날짜라 근무일이다
        assertThat(a.getWorkHours()).isEqualTo(24.0);
        assertThat(a.getBasePay()).isEqualTo(240_000);
        assertThat(a.getWeeklyHolidayPay()).isEqualTo(40_000); // 1/4 주만. 1/1 토막 주는 12월 귀속

        WorkerRow b = row(r, 2L); // 15시간 미만, 가산 없음: null 이 아니라 0
        assertThat(b.getHourlyWage()).isEqualTo(11_000);
        assertThat(b.getWorkDays()).isEqualTo(2); // 1/5, 1/6
        assertThat(b.getBasePay()).isEqualTo(88_000);
        assertThat(b.getWeeklyHolidayPay()).isZero();
        assertThat(b.getOvertimePremium()).isZero();
        assertThat(b.getNightPremium()).isZero();
        assertThat(b.getTotalPay()).isEqualTo(88_000);

        WorkerRow c = row(r, 3L);
        assertThat(c.getEmploymentType()).isEqualTo(Worker.EmploymentType.FULL_TIME);
        assertThat(c.getHourlyWage()).isEqualTo(12_000);
        // 1/4~1/9 여섯 날. 연차만 있는 1/11 은 근무일이 아니고(세면 7), 주 판정용으로 넘어온 12/28·12/29 는 이웃 달이라 세지 않는다(세면 8)
        assertThat(c.getWorkDays()).isEqualTo(6);
        assertThat(c.getWorkHours()).isEqualTo(48.0);
        assertThat(c.getLeaveHours()).isEqualTo(8.0);
        assertThat(c.getBasePay()).isEqualTo(12_000 * 56);
        assertThat(c.getWeeklyHolidayPay()).isEqualTo(96_000); // 1/4 주만. 1/11 주는 연차 8시간뿐
        assertThat(c.getOvertimePremium()).isEqualTo(48_000);

        WorkerRow m = row(r, 4L);
        assertThat(m.getHourlyWage()).isEqualTo(10_700);
        assertThat(m.getWorkDays()).isEqualTo(1); // 1/12
        assertThat(m.getBasePay()).isEqualTo(53_500);
        assertThat(m.getNightPremium()).isEqualTo(5_350);

        WorkerRow x = row(r, 5L); // 퇴사자: 1/4 하루 3시간
        assertThat(x.getHourlyWage()).isEqualTo(10_700);
        assertThat(x.getWorkDays()).isEqualTo(1);
        assertThat(x.getTotalPay()).isEqualTo(32_100);
    }

    @Test
    void under5StoreShowsZeroPremiumsNotNull() {
        ScheduleReportDto.Response r = january(Store.Scale.UNDER_5);

        assertThat(r.getWorkers()).allSatisfy(w -> {
            assertThat(w.getOvertimePremium()).isZero();
            assertThat(w.getNightPremium()).isZero();
        });
        assertThat(r.getWorkers().stream().mapToLong(WorkerRow::getTotalPay).sum()).isEqualTo(r.getSummary().getTotalLaborCost());
    }

    @Test
    void deductionsArePerRowFromTotalPayAndSumIntoTheSummary() {
        over.setDeductionType(Worker.DeductionType.BUSINESS_3_3);
        full.setDeductionType(Worker.DeductionType.INSURANCE_4);
        ScheduleReportDto.Response r = january(Store.Scale.OVER_5);

        long deductions = 0;
        for (WorkerRow w : r.getWorkers()) {
            ScheduleReportDto.Deductions expected =
                    DeductionCalculator.calculate(w.getDeductionType(), w.getTotalPay(), java.time.YearMonth.of(2027, 1));
            assertThat(w.getDeductions().getTotal()).isEqualTo(expected.getTotal());
            assertThat(w.getNetPay()).isEqualTo(w.getTotalPay() - w.getDeductions().getTotal());
            deductions += w.getDeductions().getTotal();
        }
        assertThat(row(r, 1L).getDeductions().getIncomeTax()).isPositive();
        assertThat(row(r, 3L).getDeductions().getNationalPension()).isPositive();
        assertThat(row(r, 2L).getDeductions().getTotal()).isZero();
        assertThat(r.getSummary().getTotalDeductions()).isEqualTo(deductions).isPositive();
        assertThat(r.getSummary().getTotalNetPay()).isEqualTo(r.getSummary().getTotalLaborCost() - deductions);
        // 이번 달 행이 있고 NONE 인 사람만(근무 없는 6번은 행이 없어 빠진다)
        assertThat(r.getDeductionUnset()).extracting(ScheduleReportDto.Person::getWorkerId).containsExactly(2L, 4L, 5L);
        assertThat(r.getWarnings()).contains("4대보험은 2026년 근로자 부담 요율로 계산했고 근로소득세(간이세액)는 빠져 있습니다.");
    }

    @Test
    void noInsuranceWarningWithoutFourInsuranceWorkers() {
        ScheduleReportDto.Response r = january(Store.Scale.UNDER_5);
        assertThat(r.getWarnings()).noneMatch(w -> w.startsWith("4대보험"));
        assertThat(r.getSummary().getTotalDeductions()).isZero();
        assertThat(r.getSummary().getTotalNetPay()).isEqualTo(r.getSummary().getTotalLaborCost());
        assertThat(r.getDeductionUnset()).hasSize(r.getWorkers().size());
    }
}
