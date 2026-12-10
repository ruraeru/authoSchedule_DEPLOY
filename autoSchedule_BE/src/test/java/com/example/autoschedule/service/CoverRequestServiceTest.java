package com.example.autoschedule.service;

import com.example.autoschedule.dto.CoverRequestDto;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 대타 요청: 알바생은 자기 앞날 근무에만 내고, 사장님이 넘기면 근무와 변경 내역이 함께 바뀐다. 날짜는 오늘 기준으로 잡는다. */
class CoverRequestServiceTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final ScheduleRepository schedules = mock(ScheduleRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final CoverRequestRepository requests = mock(CoverRequestRepository.class);
    final ScheduleService scheduleService = new ScheduleService(new CurrentStore(stores), schedules, mock(ShiftRepository.class), workers,
            mock(PartRepository.class), mock(WorkerAvailabilityRepository.class), new ReportService(new CurrentStore(stores), schedules, workers));
    final AttendanceService attendance = mock(AttendanceService.class);
    final CoverRequestService service = new CoverRequestService(requests, new CurrentStore(stores), schedules, workers, scheduleService, attendance);

    /** 저장소 흉내: save 한 요청을 담아 두고 조회 메서드가 여기서 고른다 */
    final List<CoverRequest> saved = new ArrayList<>();

    final LocalDate today = LocalDate.now();
    final LocalDate tomorrow = today.plusDays(1);
    final Store store = new Store();
    final Worker a = worker(1L, "가");
    final Worker b = worker(2L, "나");
    final Worker c = worker(3L, "다");
    final Part open = part(10L, "오픈", 8, 12);
    final Part close = part(11L, "마감", 17, 22);
    final Schedule schedule = schedule(2L, tomorrow);
    final Shift s1 = shift("s1", a, tomorrow, open);
    final Shift s2 = shift("s2", b, tomorrow, open);

    Worker worker(long id, String name) {
        Worker w = new Worker();
        w.setId(id);
        w.setName(name);
        w.setStore(store);
        w.setEmploymentType(Worker.EmploymentType.PART_TIME);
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

    static Shift shift(String id, Worker w, LocalDate date, Part p) {
        Shift s = new Shift();
        s.setId(id);
        s.setWorker(w);
        s.setPart(p);
        s.setWorkDate(date);
        s.setStartTime(p.getStartTime());
        s.setEndTime(p.getEndTime());
        s.setBreakMinutes(0);
        return s;
    }

    Schedule schedule(long id, LocalDate month) {
        Schedule s = new Schedule();
        s.setId(id);
        s.setStore(store);
        s.setTargetYearMonth(YearMonth.from(month).toString());
        s.setGenerationType(Schedule.GenerationType.MANUAL);
        s.setStatus(Schedule.Status.CONFIRMED);
        return s;
    }

    @BeforeEach
    void setUp() {
        store.setId(7L);
        store.setScale(Store.Scale.UNDER_5);
        store.setMinimumWage(10_320);
        schedule.addShift(s1);
        schedule.addShift(s2);
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(schedules.findByStoreIdOrderByTargetYearMonthDesc(7L)).thenReturn(List.of(schedule));
        when(schedules.findByStoreIdAndTargetYearMonth(eq(7L), anyString())).thenReturn(List.of());
        when(workers.findByStoreIdOrderById(7L)).thenReturn(List.of(a, b, c));
        when(workers.findByStoreIdAndRetiredAtIsNullOrderById(7L)).thenReturn(List.of(a, b, c));
        for (Worker w : List.of(a, b, c)) when(workers.findByIdAndStoreId(w.getId(), 7L)).thenReturn(Optional.of(w));

        when(requests.save(any())).thenAnswer(inv -> {
            CoverRequest r = inv.getArgument(0);
            r.setId((long) saved.size() + 1);
            saved.add(r);
            return r;
        });
        when(requests.findByStoreIdAndStatusOrderByWorkDateAscStartTimeAsc(anyLong(), anyString())).thenAnswer(inv -> saved.stream()
                .filter(r -> r.getStoreId().equals(inv.getArgument(0)) && r.getStatus().equals(inv.getArgument(1))).toList());
        when(requests.findByIdAndStoreId(anyLong(), anyLong())).thenAnswer(inv -> saved.stream()
                .filter(r -> r.getId().equals(inv.getArgument(0)) && r.getStoreId().equals(inv.getArgument(1))).findFirst());
        when(requests.findByIdAndWorkerId(anyLong(), anyLong())).thenAnswer(inv -> saved.stream()
                .filter(r -> r.getId().equals(inv.getArgument(0)) && r.getWorkerId().equals(inv.getArgument(1))).findFirst());
        when(requests.findTop30ByWorkerIdAndStatusNotOrderByCreatedAtDescIdDesc(anyLong(), anyString())).thenAnswer(inv -> saved.stream()
                .filter(r -> r.getWorkerId().equals(inv.getArgument(0)) && !r.getStatus().equals(inv.getArgument(1))).toList());
    }

    private static HttpStatus status(Throwable t) {
        assertThat(t).isInstanceOf(ApiException.class);
        return ((ApiException) t).getStatus();
    }

    private CoverRequestDto.Mine request(Worker w, String shiftId) {
        return service.create(w, new CoverRequestDto.CreateRequest(shiftId, " 병원 "));
    }

    @Test
    void aWorkerRequestsCoverForTheirOwnFutureShift() {
        CoverRequestDto.Mine got = request(a, "s1");

        assertThat(got.status()).isEqualTo(CoverRequest.OPEN);
        assertThat(got.shiftId()).isEqualTo("s1");
        assertThat(got.reason()).isEqualTo("병원");
        assertThat(got.summary()).endsWith("오픈 08:00–12:00");
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getStoreId()).isEqualTo(7L);
        assertThat(saved.get(0).getWorkerId()).isEqualTo(1L);
    }

    @Test
    void aWorkerCannotRequestSomeoneElsesShiftOrAPastShift() {
        assertThat(status(catchThrowable(() -> request(a, "s2")))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(status(catchThrowable(() -> request(a, "nope")))).isEqualTo(HttpStatus.NOT_FOUND);

        s1.setWorkDate(today.minusDays(1));
        assertThat(status(catchThrowable(() -> request(a, "s1")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(saved).isEmpty();
    }

    @Test
    void aShiftInADraftScheduleCannotBeRequested() {
        schedule.setStatus(Schedule.Status.DRAFT);
        assertThat(status(catchThrowable(() -> request(a, "s1")))).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void aSecondOpenRequestForTheSameShiftIsRejectedButAllowedAfterADecline() {
        Long id = request(a, "s1").id();
        assertThat(status(catchThrowable(() -> request(a, "s1")))).isEqualTo(HttpStatus.CONFLICT);

        service.decline(1L, id);
        assertThat(request(a, "s1").status()).isEqualTo(CoverRequest.OPEN);
    }

    @Test
    void openRequestsPerWorkerAndRequestsPerDayAreCapped() {
        for (int i = 0; i < CoverRequestService.MAX_OPEN; i++) {
            schedule.addShift(shift("x" + i, a, tomorrow.plusDays(i + 1), open));
            request(a, "x" + i);
        }
        assertThat(status(catchThrowable(() -> request(a, "s1")))).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        // 다른 사람은 영향이 없다. 하루 한도는 따로 센다
        assertThat(request(b, "s2").status()).isEqualTo(CoverRequest.OPEN);
        when(requests.countByWorkerIdAndCreatedAtAfter(eq(3L), any())).thenReturn((long) CoverRequestService.MAX_PER_DAY);
        schedule.addShift(shift("s3", c, tomorrow, close));
        assertThat(status(catchThrowable(() -> request(c, "s3")))).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void aWorkerSeesAndCancelsOnlyTheirOwnRequests() {
        Long mine = request(a, "s1").id();
        request(b, "s2");

        assertThat(service.mine(a)).extracting(CoverRequestDto.Mine::id).containsExactly(mine);
        assertThat(status(catchThrowable(() -> service.cancel(b, mine)))).isEqualTo(HttpStatus.NOT_FOUND);

        service.cancel(a, mine);
        assertThat(saved.get(0).getStatus()).isEqualTo(CoverRequest.CANCELED);
        assertThat(service.mine(a)).isEmpty();
        assertThat(status(catchThrowable(() -> service.cancel(a, mine)))).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void approvingReassignsTheShiftRecordsChangesForBothWorkersAndClosesTheRequest() {
        Long id = request(a, "s1").id();

        service.approve(1L, id, 3L);

        assertThat(s1.getWorker()).isSameAs(c);
        assertThat(schedule.getShifts()).hasSize(2);
        assertThat(schedule.getChanges())
                .extracting(x -> x.getWorker().getId(), ScheduleChange::getKind, ScheduleChange::getWorkDate, ScheduleChange::getSummary)
                .containsExactlyInAnyOrder(
                        tuple(1L, ScheduleChange.REMOVED, tomorrow, saved.get(0).getSummary()),
                        tuple(3L, ScheduleChange.ADDED, tomorrow, saved.get(0).getSummary()));
        assertThat(schedule.getUpdatedAt()).isNotNull(); // 근무표 행이 바뀌어야 version 이 오른다
        assertThat(saved.get(0).getStatus()).isEqualTo(CoverRequest.APPROVED);
        assertThat(saved.get(0).getResolvedAt()).isNotNull();
        assertThat(service.pending(1L)).isEmpty();
        assertThat(service.mine(a)).extracting(CoverRequestDto.Mine::status, CoverRequestDto.Mine::shiftId)
                .containsExactly(tuple(CoverRequest.APPROVED, null));
        assertThat(status(catchThrowable(() -> service.approve(1L, id, 3L)))).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void approvingWithAReplacementTheValidatorRejectsLeavesEverythingUnchanged() {
        Long id = request(a, "s1").id();

        // 나: 같은 시간에 이미 근무(s2) → 겹침
        Throwable overlap = catchThrowable(() -> service.approve(1L, id, 2L));
        assertThat(status(overlap)).isEqualTo(HttpStatus.CONFLICT);
        assertThat(overlap.getMessage()).contains("겹칩니다");

        // 다: 그날 휴무 요청
        c.getDaysOff().add(tomorrow);
        assertThat(status(catchThrowable(() -> service.approve(1L, id, 3L)))).isEqualTo(HttpStatus.CONFLICT);
        // 본인, 퇴사자, 다른 매장 사람
        assertThat(status(catchThrowable(() -> service.approve(1L, id, 1L)))).isEqualTo(HttpStatus.BAD_REQUEST);
        c.getDaysOff().clear();
        c.setRetiredAt(today);
        assertThat(status(catchThrowable(() -> service.approve(1L, id, 3L)))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> service.approve(1L, id, 99L)))).isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(s1.getWorker()).isSameAs(a);
        assertThat(schedule.getChanges()).isEmpty();
        assertThat(schedule.getUpdatedAt()).isNull();
        assertThat(saved.get(0).getStatus()).isEqualTo(CoverRequest.OPEN);
    }

    @Test
    void pendingListsWhoCanTakeTheShiftAndWhyNot() {
        request(a, "s1");
        c.setMinor(true);
        schedule.addShift(shift("s3", c, tomorrow, close)); // 08–12 + 17–22 = 9시간 > 연소자 7시간

        List<CoverRequestDto.Pending> got = service.pending(1L);

        assertThat(got).hasSize(1);
        assertThat(got.get(0).staffName()).isEqualTo("가");
        assertThat(got.get(0).date()).isEqualTo(tomorrow.toString());
        assertThat(got.get(0).start()).isEqualTo("08:00");
        assertThat(got.get(0).end()).isEqualTo("12:00");
        assertThat(got.get(0).reason()).isEqualTo("병원");
        assertThat(got.get(0).candidates()).extracting(CoverRequestDto.Candidate::id).containsExactly(2L, 3L);
        assertThat(got.get(0).candidates().get(0).blocked()).contains("겹칩니다");
        assertThat(got.get(0).candidates().get(1).blocked()).contains("연소자");
        // 목록을 만들면서 근무표를 건드리지 않는다
        assertThat(s1.getWorker()).isSameAs(a);
        assertThat(schedule.getChanges()).isEmpty();
    }

    @Test
    void decliningChangesNothingInTheSchedule() {
        Long id = request(a, "s1").id();

        service.decline(1L, id);

        assertThat(saved.get(0).getStatus()).isEqualTo(CoverRequest.DECLINED);
        assertThat(s1.getWorker()).isSameAs(a);
        assertThat(schedule.getChanges()).isEmpty();
        assertThat(schedule.getUpdatedAt()).isNull();
        assertThat(service.mine(a)).extracting(CoverRequestDto.Mine::status).containsExactly(CoverRequest.DECLINED);
        assertThat(status(catchThrowable(() -> service.decline(1L, id)))).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void aRequestWhoseShiftChangedCannotBeApprovedAndIsClosedOnTheNextRead() {
        Long moved = request(a, "s1").id();
        s1.setStartTime(LocalTime.of(9, 0)); // 사장님이 시각을 고쳐 저장

        assertThat(status(catchThrowable(() -> service.approve(1L, moved, 3L)))).isEqualTo(HttpStatus.CONFLICT);
        assertThat(s1.getWorker()).isSameAs(a);
        assertThat(service.pending(1L)).isEmpty();
        assertThat(saved.get(0).getStatus()).isEqualTo(CoverRequest.CLOSED);

        // 다른 사람에게 넘어간 근무, 지워진 근무표도 마찬가지
        Long given = request(b, "s2").id();
        s2.setWorker(c);
        assertThat(status(catchThrowable(() -> service.approve(1L, given, 1L)))).isEqualTo(HttpStatus.CONFLICT);
        assertThat(service.mine(b)).extracting(CoverRequestDto.Mine::status).containsExactly(CoverRequest.CLOSED);

        s2.setWorker(b);
        Long gone = request(b, "s2").id();
        when(schedules.findByStoreIdOrderByTargetYearMonthDesc(7L)).thenReturn(List.of());
        assertThat(status(catchThrowable(() -> service.approve(1L, gone, 3L)))).isEqualTo(HttpStatus.CONFLICT);
        assertThat(service.pending(1L)).isEmpty();
        assertThat(saved).extracting(CoverRequest::getStatus).containsOnly(CoverRequest.CLOSED);
    }

    @Test
    void aRequestSurvivesASaveThatOnlyRenumbersTheShift() {
        Long id = request(a, "s1").id();
        s1.setId("new-id"); // 내용은 같고 id 만 바뀐 저장

        assertThat(service.mine(a)).extracting(CoverRequestDto.Mine::shiftId).containsExactly("new-id");
        service.approve(1L, id, 3L);
        assertThat(s1.getWorker()).isSameAs(c);
    }

    @Test
    void theOwnerOfAnotherStoreCannotSeeOrResolveIt() {
        Long id = request(a, "s1").id();
        Store other = new Store();
        other.setId(8L);
        when(stores.findFirstByUserIdOrderByIdAsc(2L)).thenReturn(Optional.of(other));

        assertThat(service.pending(2L)).isEmpty();
        assertThat(status(catchThrowable(() -> service.approve(2L, id, 3L)))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(status(catchThrowable(() -> service.decline(2L, id)))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(saved.get(0).getStatus()).isEqualTo(CoverRequest.OPEN);
        assertThat(s1.getWorker()).isSameAs(a);
        verify(requests, never()).findAll();
    }

    @Test
    void aShiftAlreadyClockedOutOfCannotBeRequested() {
        when(attendance.clockedOut(s1)).thenReturn(true);
        Throwable t = catchThrowable(() -> request(a, "s1"));
        assertThat(status(t)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(t).hasMessage("이미 퇴근한 근무는 대타를 요청할 수 없습니다.");
        assertThat(saved).isEmpty();
    }

    @Test
    void theSummaryWritesAnOvernightEndAsNextDayClockTime() {
        Shift late = shift("s9", a, tomorrow, part(12L, "야간", 22, 2));
        Shift midnight = shift("s10", a, tomorrow, part(13L, "마감", 17, 0));
        assertThat(ScheduleService.slot(late)).isEqualTo("야간 22:00–다음날 02:00");
        assertThat(ScheduleService.slot(midnight)).isEqualTo("마감 17:00–24:00");
        assertThat(ScheduleService.slot(s1)).isEqualTo("오픈 08:00–12:00");
        assertThat(ScheduleService.describe(late)).endsWith(") 야간 22:00–다음날 02:00");
    }
}
