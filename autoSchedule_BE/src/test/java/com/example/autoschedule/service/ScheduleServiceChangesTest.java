package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.dto.ScheduleDto.ShiftBody;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 확정된 근무표를 고쳐 저장하면 바뀐 사람별로 변경 내역이 남는다. 2026-11-03 은 화요일. */
class ScheduleServiceChangesTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final ScheduleRepository schedules = mock(ScheduleRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final PartRepository parts = mock(PartRepository.class);
    final ScheduleService service = new ScheduleService(new CurrentStore(stores), schedules, mock(ShiftRepository.class), workers,
            parts, mock(WorkerAvailabilityRepository.class), new ReportService(new CurrentStore(stores), schedules, workers));

    final Store store = new Store();
    final Worker a = worker(1L, "가", Worker.EmploymentType.PART_TIME);
    final Worker b = worker(2L, "나", Worker.EmploymentType.PART_TIME);
    final Worker c = worker(3L, "다", Worker.EmploymentType.PART_TIME);
    final Worker d = worker(4L, "라", Worker.EmploymentType.PART_TIME);
    final Worker full = worker(5L, "직원", Worker.EmploymentType.FULL_TIME);
    final Part open = part(10L, "오픈", 8, 12);
    final Part close = part(11L, "마감", 17, 22);
    final Schedule schedule = new Schedule();

    static Worker worker(long id, String name, Worker.EmploymentType type) {
        Worker w = new Worker();
        w.setId(id);
        w.setName(name);
        w.setEmploymentType(type);
        w.setHourlyWage(11_000);
        return w;
    }

    static Part part(long id, String name, int start, int end) {
        Part p = new Part();
        p.setId(id);
        p.setName(name);
        p.setStartTime(LocalTime.of(start, 0));
        p.setEndTime(LocalTime.of(end, 0));
        return p;
    }

    static Shift shift(String id, Worker w, String date, Part p) {
        Shift s = new Shift();
        s.setId(id);
        s.setWorker(w);
        s.setPart(p);
        s.setWorkDate(LocalDate.parse(date));
        s.setStartTime(p.getStartTime());
        s.setEndTime(p.getEndTime());
        s.setBreakMinutes(30);
        return s;
    }

    static ShiftBody body(String id, Worker w, String date, Part p) {
        return ShiftBody.builder().id(id).staffId(w.getId()).date(date).partId(String.valueOf(p.getId())).build();
    }

    static ScheduleDto.SaveShiftsRequest request(ShiftBody... bodies) {
        ScheduleDto.SaveShiftsRequest req = new ScheduleDto.SaveShiftsRequest();
        req.setVersion(0L); // 새 Schedule 의 version 은 0. 확정본 저장은 version 이 있어야 한다
        req.setShifts(new ArrayList<>(List.of(bodies)));
        return req;
    }

    @BeforeEach
    void setUp() {
        store.setId(7L);
        store.setScale(Store.Scale.UNDER_5);
        store.setMinimumWage(10_320);
        schedule.setId(2L);
        schedule.setStore(store);
        schedule.setTargetYearMonth("2026-11");
        schedule.setGenerationType(Schedule.GenerationType.MANUAL);
        schedule.setStatus(Schedule.Status.CONFIRMED);
        schedule.addShift(shift("s1", a, "2026-11-03", open));
        schedule.addShift(shift("s2", b, "2026-11-03", close));
        schedule.addShift(shift("s3", d, "2026-11-04", open));
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(schedules.findByIdAndStoreId(2L, 7L)).thenReturn(Optional.of(schedule));
        when(schedules.findByStoreIdAndTargetYearMonth(eq(7L), anyString())).thenReturn(List.of());
        when(workers.findByStoreIdOrderById(7L)).thenReturn(List.of(a, b, c, d, full));
        when(parts.findByStoreIdOrderByStartTime(7L)).thenReturn(List.of(open, close));
    }

    /** 가: 오픈 → 마감, 나: 삭제, 다: 추가, 라: 그대로 */
    ScheduleDto.SaveShiftsRequest edited() {
        return request(body("s1", a, "2026-11-03", close), body("s3", d, "2026-11-04", open), body("s4", c, "2026-11-05", open));
    }

    @Test
    void savingADraftRecordsNothing() {
        schedule.setStatus(Schedule.Status.DRAFT);

        ScheduleDto.Response res = service.saveAll(1L, 2L, edited());

        assertThat(schedule.getChanges()).isEmpty();
        assertThat(res.getChangedWorkers()).isZero();
        assertThat(schedule.getShifts()).extracting(Shift::getId).containsExactlyInAnyOrder("s1", "s3", "s4");
    }

    @Test
    void savingAConfirmedScheduleRecordsAddedRemovedAndChangedPerWorker() {
        ScheduleDto.Response res = service.saveAll(1L, 2L, edited());

        assertThat(schedule.getChanges())
                .extracting(x -> x.getWorker().getId(), ScheduleChange::getKind, x -> x.getWorkDate().toString(), ScheduleChange::getSummary)
                .containsExactlyInAnyOrder(
                        tuple(1L, ScheduleChange.CHANGED, "2026-11-03", "11/3(화) 오픈 08:00–12:00 → 마감 17:00–22:00"),
                        tuple(2L, ScheduleChange.REMOVED, "2026-11-03", "11/3(화) 마감 17:00–22:00"),
                        tuple(3L, ScheduleChange.ADDED, "2026-11-05", "11/5(목) 오픈 08:00–12:00"));
        assertThat(schedule.getChanges()).allSatisfy(x -> {
            assertThat(x.getSchedule()).isSameAs(schedule);
            assertThat(x.getChangedAt()).isNotNull();
        });
        assertThat(res.getChangedWorkers()).isEqualTo(3);
        assertThat(res.getStatus()).isEqualTo(Schedule.Status.CONFIRMED);
    }

    @Test
    void movingAShiftToAnotherDayOrPersonIsDescribedForEachWorker() {
        // s1: 같은 사람, 날짜만 이동 / s2: 나 → 다 로 사람이 바뀜
        service.saveAll(1L, 2L, request(body("s1", a, "2026-11-06", open), body("s2", c, "2026-11-03", close),
                body("s3", d, "2026-11-04", open)));

        assertThat(schedule.getChanges())
                .extracting(x -> x.getWorker().getId(), ScheduleChange::getKind, ScheduleChange::getSummary)
                .containsExactlyInAnyOrder(
                        tuple(1L, ScheduleChange.CHANGED, "11/3(화) 오픈 08:00–12:00 → 11/6(금) 오픈 08:00–12:00"),
                        tuple(2L, ScheduleChange.REMOVED, "11/3(화) 마감 17:00–22:00"),
                        tuple(3L, ScheduleChange.ADDED, "11/3(화) 마감 17:00–22:00"));
    }

    @Test
    void savingWithNoActualDifferenceRecordsNothing() {
        // s3 은 id 만 새로 붙었고 내용은 같다
        ScheduleDto.Response res = service.saveAll(1L, 2L, request(body("s1", a, "2026-11-03", open),
                body("s2", b, "2026-11-03", close), body("new-id", d, "2026-11-04", open)));

        assertThat(schedule.getChanges()).isEmpty();
        assertThat(res.getChangedWorkers()).isZero();
    }

    @Test
    void aConfirmedScheduleRejectsTentativeShifts() {
        ShiftBody tentative = ShiftBody.builder().id("t").staffId(full.getId()).date("2026-11-05").tentative(true).build();

        Throwable t = catchThrowable(() -> service.saveAll(1L, 2L, request(tentative)));

        assertThat(t).isInstanceOf(ApiException.class);
        assertThat(((ApiException) t).getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(schedule.getChanges()).isEmpty();
        assertThat(schedule.getShifts()).hasSize(3);
    }
}
