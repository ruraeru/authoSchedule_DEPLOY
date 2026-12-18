package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.dto.StaffDto;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 한 사장님(1)의 매장 A(7, 먼저 만든 것)와 B(8). 요청은 X-Store-Id: 8 로 온다.
 * A 의 구성원·근무표·템플릿·대타 요청·출퇴근 기록은 B 요청에서 보이지도 바뀌지도 않아야 한다.
 * 저장소 mock 은 A 의 것만 돌려주게 해 두었으므로, A 의 storeId(7)로 조회가 한 번이라도 나가면 테스트가 잡는다.
 */
class MultiStoreIsolationTest {

    static final long A = 7L, B = 8L;

    final StoreRepository stores = mock(StoreRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final ScheduleRepository schedules = mock(ScheduleRepository.class);
    final TemplateRepository templates = mock(TemplateRepository.class);
    final CoverRequestRepository requests = mock(CoverRequestRepository.class);
    final AttendanceRepository records = mock(AttendanceRepository.class);
    final ShiftRepository shifts = mock(ShiftRepository.class);
    final WorkerAvailabilityRepository availability = mock(WorkerAvailabilityRepository.class);
    final CurrentStore current = new CurrentStore(stores);

    final ReportService report = new ReportService(current, schedules, workers);
    final StoreService storeService = new StoreService(stores, current, mock(UserRepository.class), availability, workers, shifts);
    final StaffService staff = new StaffService(current, workers, availability, storeService, shifts, schedules, report,
            mock(ScheduleChangeRepository.class), requests, records);
    final ScheduleService scheduleService = new ScheduleService(current, schedules, shifts, workers,
            mock(PartRepository.class), availability, report);
    final TemplateService templateService = new TemplateService(current, templates, schedules, workers,
            mock(PartRepository.class), availability, JsonMapper.builder().build(), report);
    final AttendanceService attendance = new AttendanceService(records, current, schedules, shifts, workers);
    final CoverRequestService cover = new CoverRequestService(requests, current, schedules, workers, scheduleService, attendance);

    final Store a = store(A);
    final Store b = store(B);
    final Worker workerOfA = new Worker();
    final Schedule scheduleOfA = new Schedule();

    MultiStoreIsolationTest() {
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(a));
        when(stores.findFirstWithLockByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(a));
        when(stores.findByIdAndUserId(B, 1L)).thenReturn(Optional.of(b));
        when(stores.findWithLockByIdAndUserId(B, 1L)).thenReturn(Optional.of(b));

        workerOfA.setId(70L);
        workerOfA.setName("A 알바");
        workerOfA.setStore(a);
        workerOfA.setEmploymentType(Worker.EmploymentType.PART_TIME);
        workerOfA.setHourlyWage(10_000);
        workerOfA.setPinHash("pin");
        scheduleOfA.setId(700L);
        scheduleOfA.setStore(a);
        scheduleOfA.setTargetYearMonth("2026-12");
        scheduleOfA.setStatus(Schedule.Status.CONFIRMED);

        // A 의 데이터는 A 의 storeId 로만 나온다
        when(workers.findByStoreIdOrderById(A)).thenReturn(List.of(workerOfA));
        when(workers.findByStoreIdAndRetiredAtIsNullOrderById(A)).thenReturn(List.of(workerOfA));
        when(workers.findByIdAndStoreId(70L, A)).thenReturn(Optional.of(workerOfA));
        when(schedules.findByStoreIdOrderByTargetYearMonthDesc(A)).thenReturn(List.of(scheduleOfA));
        when(schedules.findByIdAndStoreId(700L, A)).thenReturn(Optional.of(scheduleOfA));
        when(templates.findByStoreIdOrderByCreatedAtDesc(A)).thenReturn(List.of(new Template()));
        when(templates.findByIdAndStoreId(7000L, A)).thenReturn(Optional.of(new Template()));
        when(requests.findByIdAndStoreId(70000L, A)).thenReturn(Optional.of(new CoverRequest()));
        when(records.findByIdAndStoreId(700000L, A)).thenReturn(Optional.of(new Attendance()));
        when(schedules.save(any(Schedule.class))).thenAnswer(i -> i.getArgument(0));
        when(workers.saveAndFlush(any(Worker.class))).thenAnswer(i -> i.getArgument(0));

        CurrentStoreTest.header(String.valueOf(B));
    }

    static Store store(long id) {
        Store s = new Store();
        s.setId(id);
        s.setScale(Store.Scale.UNDER_5);
        return s;
    }

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static void is404(Runnable call) {
        Throwable t = catchThrowable(call::run);
        assertThat(t).isInstanceOf(ApiException.class);
        assertThat(((ApiException) t).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void listsUnderBShowNothingOfA() {
        assertThat(staff.list(1L)).isEmpty();
        assertThat(scheduleService.list(1L)).isEmpty();
        assertThat(templateService.list(1L)).isEmpty();
        assertThat(cover.pending(1L)).isEmpty();
        assertThat(attendance.today(1L)).isEmpty();

        verify(workers, org.mockito.Mockito.atLeastOnce()).findByStoreIdOrderById(B);
        verify(schedules).findByStoreIdOrderByTargetYearMonthDesc(B);
        verify(templates).findByStoreIdOrderByCreatedAtDesc(B);
        verify(workers, never()).findByStoreIdOrderById(A);
        verify(workers, never()).findByStoreIdAndRetiredAtIsNullOrderById(A);
        verify(schedules, never()).findByStoreIdOrderByTargetYearMonthDesc(A);
        verify(schedules, never()).findByStoreIdAndTargetYearMonthAndStatus(eq(A), any(), any());
        verify(templates, never()).findByStoreIdOrderByCreatedAtDesc(A);
        verify(requests, never()).findByStoreIdAndStatusOrderByWorkDateAscStartTimeAsc(eq(A), any());
        verify(records, never()).findByStoreIdAndWorkDateBetween(eq(A), any(), any());
    }

    @Test
    void idsOfAAre404UnderBAndNothingOfAIsWritten() {
        StaffDto.Request body = new StaffDto.Request("바꾼 이름", Worker.EmploymentType.FULL_TIME, "정직원", 12_000, false,
                40, null, null, null, "", List.of(), null, null);
        is404(() -> staff.update(1L, 70L, body));
        is404(() -> staff.delete(1L, 70L));
        is404(() -> staff.retire(1L, 70L));
        is404(() -> staff.resetPin(1L, 70L));
        is404(() -> scheduleService.get(1L, 700L));
        is404(() -> scheduleService.delete(1L, 700L));
        is404(() -> scheduleService.confirm(1L, 700L));
        is404(() -> report.report(1L, 700L));
        is404(() -> templateService.delete(1L, 7000L));
        is404(() -> cover.decline(1L, 70000L));
        is404(() -> cover.approve(1L, 70000L, 70L));
        is404(() -> attendance.delete(1L, 700000L));
        is404(() -> attendance.month(1L, 700L));

        assertThat(workerOfA.getName()).isEqualTo("A 알바");
        assertThat(workerOfA.getPinHash()).isEqualTo("pin");
        assertThat(workerOfA.getRetiredAt()).isNull();
        verify(workers, never()).delete(any());
        verify(workers, never()).saveAndFlush(any());
        verify(schedules, never()).delete(any());
        verify(templates, never()).delete(any());
        verify(records, never()).delete(any());
        verify(shifts, never()).deleteByWorkerId(anyLong());
        // A 의 id 는 언제나 B 의 storeId 와 함께 조회되었다
        verify(workers, never()).findByIdAndStoreId(anyLong(), eq(A));
        verify(schedules, never()).findByIdAndStoreId(anyLong(), eq(A));
        verify(templates, never()).findByIdAndStoreId(anyLong(), eq(A));
        verify(requests, never()).findByIdAndStoreId(anyLong(), eq(A));
        verify(records, never()).findByIdAndStoreId(anyLong(), eq(A));
    }

    @Test
    void writesUnderBLandInB() {
        ScheduleDto.CreateRequest req = new ScheduleDto.CreateRequest();
        req.setPeriodStart(LocalDate.of(2026, 12, 1));
        scheduleService.create(1L, req);
        ArgumentCaptor<Schedule> savedSchedule = ArgumentCaptor.forClass(Schedule.class);
        verify(schedules).save(savedSchedule.capture());
        assertThat(savedSchedule.getValue().getStore()).isSameAs(b);
        verify(schedules, never()).findByStoreIdAndTargetYearMonthAndStatus(eq(A), any(), any()); // A 의 DRAFT 를 지우지 않는다

        staff.create(1L, new StaffDto.Request("B 직원", Worker.EmploymentType.FULL_TIME, "정직원", 12_000, false,
                40, null, null, null, "", List.of(), null, null));
        ArgumentCaptor<Worker> savedWorker = ArgumentCaptor.forClass(Worker.class);
        verify(workers).saveAndFlush(savedWorker.capture());
        assertThat(savedWorker.getValue().getStore()).isSameAs(b);
        verify(workers, never()).countByStoreId(A);
        verify(workers, never()).countByStoreIdAndRetiredAtIsNull(A);
        verify(stores, never()).saveAndFlush(any()); // 매장을 새로 만들지 않았다
    }

    /** 헤더가 없으면 예전 그대로 첫 매장 A 다: 매장이 하나인 사장님과 같은 경로. */
    @Test
    void withoutHeaderTheOldestStoreIsUsed() {
        CurrentStoreTest.header(null);
        assertThat(staff.list(1L)).hasSize(1);
        assertThat(scheduleService.get(1L, 700L).getId()).isNotNull();
        verify(workers, never()).findByStoreIdOrderById(B);
    }
}
