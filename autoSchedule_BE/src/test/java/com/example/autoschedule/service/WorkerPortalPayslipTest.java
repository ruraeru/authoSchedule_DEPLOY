package com.example.autoschedule.service;

import com.example.autoschedule.auth.LoginThrottle;
import com.example.autoschedule.auth.jwt.JwtProvider;
import com.example.autoschedule.dto.WorkerPortalDto;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Shift;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Worker;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.ScheduleChangeRepository;
import com.example.autoschedule.repository.ScheduleRepository;
import com.example.autoschedule.repository.StoreRepository;
import com.example.autoschedule.repository.WorkerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Optional;

import static com.example.autoschedule.service.ReportTotalsConsistencyTest.shift;
import static com.example.autoschedule.service.ReportTotalsConsistencyTest.worker;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 알바생 급여 명세서: 확정 근무표만, 본인 행만, 숫자는 리포트와 같다 */
class WorkerPortalPayslipTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final ScheduleRepository schedules = mock(ScheduleRepository.class);
    final ReportService report = new ReportService(new CurrentStore(stores), schedules, workers);
    final WorkerPortalService portal = new WorkerPortalService(stores, workers, schedules,
            mock(ScheduleChangeRepository.class), mock(CoverRequestService.class), mock(AttendanceService.class), report,
            mock(StaffService.class), mock(StoreService.class), new BCryptPasswordEncoder(4),
            new JwtProvider("0123456789abcdef0123456789abcdef0123456789", 1800), new LoginThrottle());

    final Store store = new Store();
    final Worker me = worker(7L, "김민준", Worker.EmploymentType.PART_TIME, 10_320);
    final Worker other = worker(8L, "이서준", Worker.EmploymentType.PART_TIME, 12_000);
    Schedule january;
    String token;

    Schedule schedule(long id, String month, Schedule.Status status, Shift... shifts) {
        Schedule s = new Schedule();
        s.setId(id);
        s.setStore(store);
        s.setTargetYearMonth(month);
        s.setStatus(status);
        s.setGenerationType(Schedule.GenerationType.MANUAL);
        for (Shift x : shifts) s.addShift(x);
        return s;
    }

    @BeforeEach
    void setUp() {
        store.setId(1L);
        store.setName("커푸치노 편의점");
        store.setBranch("명지대점");
        store.setShareCode("code");
        store.setScale(Store.Scale.UNDER_5);
        me.setStore(store);
        me.setDeductionType(Worker.DeductionType.BUSINESS_3_3);
        other.setStore(store);
        january = schedule(3L, "2027-01", Schedule.Status.CONFIRMED,
                shift("a", me, "2027-01-05", 9, 13, 0), shift("b", other, "2027-01-06", 9, 18, 60));
        Schedule decemberDraft = schedule(2L, "2026-12", Schedule.Status.DRAFT, shift("c", me, "2026-12-15", 9, 13, 0));
        Schedule novemberOthersOnly = schedule(1L, "2026-11", Schedule.Status.CONFIRMED, shift("d", other, "2026-11-10", 9, 13, 0));
        when(stores.findByShareCode("code")).thenReturn(Optional.of(store));
        when(workers.findByIdAndStoreId(7L, 1L)).thenReturn(Optional.of(me));
        when(workers.findByStoreIdOrderById(1L)).thenReturn(List.of(me, other));
        when(schedules.findByStoreIdOrderByTargetYearMonthDesc(1L)).thenReturn(List.of(january, decemberDraft, novemberOthersOnly));
        when(schedules.findByStoreIdAndTargetYearMonthAndStatus(1L, "2027-01", Schedule.Status.CONFIRMED)).thenReturn(List.of(january));
        token = portal.login("code", new WorkerPortalDto.LoginRequest(7L, "1234"), "1.1.1.1").token();
    }

    private static HttpStatus status(Throwable t) {
        assertThat(t).isInstanceOf(ApiException.class);
        return ((ApiException) t).getStatus();
    }

    @Test
    void monthsAreConfirmedSchedulesWithMyShiftsOnly() {
        assertThat(portal.payslipMonths("code", token).months()).containsExactly("2027-01");
    }

    @Test
    void payslipIsMyOwnReportRow() {
        WorkerPortalDto.Payslip p = portal.payslip("code", token, "2027-01");
        var row = report.report(store, january).getWorkers().stream().filter(r -> r.getWorkerId() == 7L).findFirst().orElseThrow();

        assertThat(p.name()).isEqualTo("김민준");
        assertThat(p.storeName()).isEqualTo("커푸치노 편의점");
        assertThat(p.branch()).isEqualTo("명지대점");
        assertThat(p.hourlyWage()).isEqualTo(10_320);
        assertThat(p.workHours()).isEqualTo(4.0);
        assertThat(p.totalPay()).isEqualTo(row.getTotalPay()).isEqualTo(4 * 10_320);
        assertThat(p.deductionType()).isEqualTo(Worker.DeductionType.BUSINESS_3_3);
        assertThat(p.deductions().getTotal()).isEqualTo(row.getDeductions().getTotal()).isPositive();
        assertThat(p.netPay()).isEqualTo(p.totalPay() - p.deductions().getTotal());
        assertThat(p.notes()).containsExactly("예상 금액입니다. 실제 지급액은 사장님께 확인하세요.");
    }

    @Test
    void monthWithoutAConfirmedScheduleIs404AndABadMonthIs400() {
        Throwable draftOnly = catchThrowable(() -> portal.payslip("code", token, "2026-12"));
        assertThat(status(draftOnly)).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(draftOnly).hasMessage("이 달 확정된 근무표가 없습니다.");
        assertThat(status(catchThrowable(() -> portal.payslip("code", token, "2027-13")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> portal.payslip("code", token, "2027-1")))).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void withoutAValidTokenNothingIsShown() {
        assertThat(status(catchThrowable(() -> portal.payslipMonths("code", "bad")))).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(status(catchThrowable(() -> portal.payslip("code", null, "2027-01")))).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
