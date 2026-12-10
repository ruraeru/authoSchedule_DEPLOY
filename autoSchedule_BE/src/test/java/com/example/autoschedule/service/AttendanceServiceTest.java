package com.example.autoschedule.service;

import com.example.autoschedule.auth.AccountService;
import com.example.autoschedule.auth.EmailVerificationTokenRepository;
import com.example.autoschedule.auth.LoginThrottle;
import com.example.autoschedule.auth.PasswordResetTokenRepository;
import com.example.autoschedule.auth.RefreshTokenRepository;
import com.example.autoschedule.controller.WorkerPortalController;
import com.example.autoschedule.dto.AttendanceDto;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 출퇴근 기록: 알바생은 확정된 자기 근무에 출근·퇴근을 한 번씩 누르고, 사장님이 보고 고친다. 시계는 고정해 둔다. */
class AttendanceServiceTest {

    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    /** 2027-01-12(화) */
    static final LocalDate D = LocalDate.of(2027, 1, 12);

    final StoreRepository stores = mock(StoreRepository.class);
    final ScheduleRepository schedules = mock(ScheduleRepository.class);
    final ShiftRepository shifts = mock(ShiftRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final AttendanceRepository records = mock(AttendanceRepository.class);

    /** 저장소 흉내: save 한 기록을 담아 두고 조회 메서드가 여기서 고른다 */
    final List<Attendance> saved = new ArrayList<>();

    final Store store = new Store();
    final Worker a = worker(1L, "가");
    final Worker b = worker(2L, "나");
    final Schedule schedule = new Schedule();
    final Shift s1 = shift("s1", a, D, 9, 13);
    final Shift s2 = shift("s2", b, D, 9, 13);
    /** 24:00 에 끝나는 마감 근무 */
    final Shift late = shift("late", a, D, 22, 0);

    Worker worker(long id, String name) {
        Worker w = new Worker();
        w.setId(id);
        w.setName(name);
        w.setStore(store);
        return w;
    }

    static Shift shift(String id, Worker w, LocalDate date, int start, int end) {
        Shift s = new Shift();
        s.setId(id);
        s.setWorker(w);
        s.setWorkDate(date);
        s.setStartTime(LocalTime.of(start, 0));
        s.setEndTime(LocalTime.of(end, 0));
        return s;
    }

    /** 그 시각에 멈춘 시계로 만든 서비스 */
    AttendanceService at(LocalDateTime now) {
        return new AttendanceService(records, new CurrentStore(stores), schedules, shifts, workers, Clock.fixed(now.atZone(ZONE).toInstant(), ZONE));
    }

    AttendanceService at(int hour, int minute) {
        return at(D.atTime(hour, minute));
    }

    @BeforeEach
    void setUp() {
        store.setId(7L);
        schedule.setId(2L);
        schedule.setStore(store);
        schedule.setTargetYearMonth("2027-01");
        schedule.setStatus(Schedule.Status.CONFIRMED);
        for (Shift s : List.of(s1, s2, late)) schedule.addShift(s);

        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(schedules.findByIdAndStoreId(2L, 7L)).thenReturn(Optional.of(schedule));
        when(schedules.findByStoreIdAndTargetYearMonthAndStatus(eq(7L), anyString(), any())).thenAnswer(inv ->
                schedule.getTargetYearMonth().equals(inv.getArgument(1)) && schedule.getStatus() == inv.getArgument(2) ? List.of(schedule) : List.of());
        when(workers.findByStoreIdOrderById(7L)).thenReturn(List.of(a, b));
        for (Worker w : List.of(a, b)) when(workers.findByIdAndStoreId(w.getId(), 7L)).thenReturn(Optional.of(w));
        when(shifts.findById(anyString())).thenAnswer(inv -> schedule.getShifts().stream().filter(s -> s.getId().equals(inv.getArgument(0))).findFirst());
        when(shifts.findByWorkerIdAndWorkDateBetween(anyLong(), any(), any())).thenAnswer(inv -> schedule.getShifts().stream()
                .filter(s -> s.getWorker().getId().equals(inv.getArgument(0)) && between(s.getWorkDate(), inv.getArgument(1), inv.getArgument(2))).toList());

        when(records.save(any())).thenAnswer(inv -> {
            Attendance r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId((long) saved.size() + 1);
                saved.add(r);
            }
            return r;
        });
        when(records.findByWorkerIdAndWorkDateAndPlannedStart(anyLong(), any(), any())).thenAnswer(inv -> saved.stream()
                .filter(r -> r.getWorkerId().equals(inv.getArgument(0)) && r.getWorkDate().equals(inv.getArgument(1))
                        && r.getPlannedStart().equals(inv.getArgument(2))).findFirst());
        when(records.findByWorkerIdAndWorkDateBetween(anyLong(), any(), any())).thenAnswer(inv -> saved.stream()
                .filter(r -> r.getWorkerId().equals(inv.getArgument(0)) && between(r.getWorkDate(), inv.getArgument(1), inv.getArgument(2))).toList());
        when(records.findByStoreIdAndWorkDateBetween(anyLong(), any(), any())).thenAnswer(inv -> saved.stream()
                .filter(r -> r.getStoreId().equals(inv.getArgument(0)) && between(r.getWorkDate(), inv.getArgument(1), inv.getArgument(2))).toList());
        when(records.findByIdAndStoreId(anyLong(), anyLong())).thenAnswer(inv -> saved.stream()
                .filter(r -> r.getId().equals(inv.getArgument(0)) && r.getStoreId().equals(inv.getArgument(1))).findFirst());
        org.mockito.Mockito.doAnswer(inv -> saved.remove((Attendance) inv.getArgument(0))).when(records).delete(any());
    }

    private static boolean between(LocalDate d, LocalDate from, LocalDate to) {
        return !d.isBefore(from) && !d.isAfter(to);
    }

    private static HttpStatus status(Throwable t) {
        assertThat(t).isInstanceOf(ApiException.class);
        return ((ApiException) t).getStatus();
    }

    private static AttendanceDto.SaveRequest edit(Worker w, LocalDate date, String start, String in, String out) {
        return new AttendanceDto.SaveRequest(w.getId(), date, start, in, out);
    }

    // ---------------------------------------------------------------- 알바생

    @Test
    void clockInWorksFrom30MinutesBeforeTheStartUntilTheEnd() {
        assertThat(status(catchThrowable(() -> at(8, 29).clockIn(a, "s1")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> at(13, 1).clockIn(a, "s1")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(saved).isEmpty();

        AttendanceDto.Mine got = at(8, 30).clockIn(a, "s1");
        assertThat(got).isEqualTo(new AttendanceDto.Mine("s1", "2027-01-12", "08:30", null));
        assertThat(saved).hasSize(1);
        Attendance r = saved.get(0);
        assertThat(r.getStoreId()).isEqualTo(7L);
        assertThat(r.getWorkerId()).isEqualTo(1L);
        assertThat(r.getPlannedStart()).isEqualTo(LocalTime.of(9, 0));
        assertThat(r.getPlannedEnd()).isEqualTo(LocalTime.of(13, 0));
        assertThat(r.isEditedByOwner()).isFalse();

        // 계획 종료 시각까지는 된다
        assertThat(at(13, 0).clockIn(b, "s2").clockIn()).isEqualTo("13:00");
    }

    @Test
    void aSecondClockInReturnsTheSameRecord() {
        at(9, 2).clockIn(a, "s1");
        // 창 밖에서 다시 눌러도 오류가 아니라 처음 기록이다
        assertThat(at(15, 0).clockIn(a, "s1").clockIn()).isEqualTo("09:02");
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getClockIn()).isEqualTo(D.atTime(9, 2));
    }

    @Test
    void theControllerRetriesOnceWhenTwoTapsRaceOnTheUniqueKey() {
        WorkerPortalService portal = mock(WorkerPortalService.class);
        AttendanceDto.Mine first = new AttendanceDto.Mine("s1", "2027-01-12", "09:02", null);
        when(portal.clockIn(eq("code"), eq("t"), any()))
                .thenThrow(new DataIntegrityViolationException("uk_attendance_shift"))
                .thenReturn(first);
        assertThat(new WorkerPortalController(portal).clockIn("code", "Bearer t", new AttendanceDto.ClockRequest("s1"))).isEqualTo(first);
    }

    @Test
    void clockOutNeedsAClockInAndWorksOnce() {
        assertThat(status(catchThrowable(() -> at(13, 0).clockOut(a, "s1")))).isEqualTo(HttpStatus.BAD_REQUEST);
        at(9, 2).clockIn(a, "s1");
        assertThat(at(13, 5).clockOut(a, "s1")).isEqualTo(new AttendanceDto.Mine("s1", "2027-01-12", "09:02", "13:05"));
        // 다시 눌러도 처음 퇴근 시각이 남는다
        assertThat(at(14, 0).clockOut(a, "s1").clockOut()).isEqualTo("13:05");
        assertThat(saved).hasSize(1);
    }

    @Test
    void clockOutClosesSixHoursAfterThePlannedEnd() {
        at(9, 0).clockIn(a, "s1");
        assertThat(status(catchThrowable(() -> at(19, 1).clockOut(a, "s1")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(at(19, 0).clockOut(a, "s1").clockOut()).isEqualTo("19:00");
    }

    @Test
    void aShiftEndingAtMidnightCanBeClockedOutAfterMidnight() {
        at(22, 1).clockIn(a, "late");
        LocalDateTime after = D.plusDays(1).atTime(0, 5);
        // 다음 날이 되어도 퇴근을 안 누른 어제 근무는 목록에 남는다
        assertThat(at(after).mine(a)).containsExactly(new AttendanceDto.Mine("late", "2027-01-12", "22:01", null));

        assertThat(at(after).clockOut(a, "late").clockOut()).isEqualTo("00:05");
        assertThat(saved.get(0).getClockOut()).isEqualTo(after);
        assertThat(at(after).mine(a)).isEmpty();
        assertThat(AttendanceService.row(late, saved.get(0), after).workedMinutes()).isEqualTo(124);
    }

    @Test
    void afterMidnightClockOutStopsAtSixInTheMorning() {
        at(22, 0).clockIn(a, "late");
        assertThat(status(catchThrowable(() -> at(D.plusDays(1).atTime(6, 1)).clockOut(a, "late")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(at(D.plusDays(1).atTime(6, 1)).mine(a)).isEmpty();
    }

    @Test
    void mineListsTodaysShiftsWithTheirRecords() {
        at(9, 2).clockIn(a, "s1");
        assertThat(at(10, 0).mine(a)).containsExactly(
                new AttendanceDto.Mine("s1", "2027-01-12", "09:02", null),
                new AttendanceDto.Mine("late", "2027-01-12", null, null));
        // 어제 근무는 누를 것이 없으면 빠진다
        assertThat(at(D.plusDays(1).atTime(10, 0)).mine(b)).isEmpty();
    }

    @Test
    void anotherWorkersShiftAndUnknownShiftAreNotFound() {
        assertThat(status(catchThrowable(() -> at(9, 0).clockIn(a, "s2")))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(status(catchThrowable(() -> at(9, 0).clockIn(a, "nope")))).isEqualTo(HttpStatus.NOT_FOUND);
        at(9, 0).clockIn(b, "s2");
        assertThat(status(catchThrowable(() -> at(13, 0).clockOut(a, "s2")))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getClockOut()).isNull();
    }

    @Test
    void aDraftScheduleHasNoClockButtons() {
        schedule.setStatus(Schedule.Status.DRAFT);
        assertThat(status(catchThrowable(() -> at(9, 0).clockIn(a, "s1")))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(at(9, 0).mine(a)).isEmpty();
        assertThat(at(9, 0).today(1L)).isEmpty();
        assertThat(status(catchThrowable(() -> at(9, 0).month(1L, 2L)))).isEqualTo(HttpStatus.CONFLICT);
    }

    // ---------------------------------------------------------------- 상태

    private static Attendance record(LocalDateTime in, LocalDateTime out) {
        Attendance r = new Attendance();
        r.setId(1L);
        r.setClockIn(in);
        r.setClockOut(out);
        return r;
    }

    @Test
    void statusBeforeAndNoShowDependOnThePlannedEnd() {
        assertThat(AttendanceService.row(s1, null, D.atTime(13, 0)))
                .extracting(AttendanceDto.Row::status, AttendanceDto.Row::statusText, AttendanceDto.Row::id)
                .containsExactly("BEFORE", "출근 전", null);
        assertThat(AttendanceService.row(s1, null, D.atTime(13, 1)))
                .extracting(AttendanceDto.Row::status, AttendanceDto.Row::statusText).containsExactly("NO_SHOW", "미출근");
    }

    @Test
    void lateMeansMoreThanFiveMinutesAfterThePlannedStart() {
        LocalDateTime now = D.atTime(14, 0);
        // 09:05:59 는 화면에 09:05 로 보이고 지각이 아니다
        AttendanceDto.Row ok = AttendanceService.row(s1, record(D.atTime(9, 5, 59), D.atTime(13, 5)), now);
        assertThat(ok).extracting(AttendanceDto.Row::status, AttendanceDto.Row::statusText, AttendanceDto.Row::lateMinutes,
                AttendanceDto.Row::workedMinutes, AttendanceDto.Row::clockIn).containsExactly("DONE", "정상", 0, 240, "09:05");
        AttendanceDto.Row lateRow = AttendanceService.row(s1, record(D.atTime(9, 6), D.atTime(13, 0)), now);
        assertThat(lateRow).extracting(AttendanceDto.Row::status, AttendanceDto.Row::statusText, AttendanceDto.Row::lateMinutes,
                AttendanceDto.Row::workedMinutes).containsExactly("DONE", "지각 6분", 6, 234);
        // 일찍 온 것은 음수가 아니라 0
        assertThat(AttendanceService.row(s1, record(D.atTime(8, 40), null), now).lateMinutes()).isZero();
    }

    @Test
    void withoutAClockOutItIsWorkingUntilSixHoursAfterTheEndThenMissing() {
        Attendance r = record(D.atTime(9, 20), null);
        assertThat(AttendanceService.row(s1, r, D.atTime(19, 0)))
                .extracting(AttendanceDto.Row::status, AttendanceDto.Row::statusText, AttendanceDto.Row::workedMinutes)
                .containsExactly("WORKING", "근무 중 · 지각 20분", null);
        assertThat(AttendanceService.row(s1, r, D.atTime(19, 1)))
                .extracting(AttendanceDto.Row::status, AttendanceDto.Row::statusText).containsExactly("NO_CLOCK_OUT", "퇴근 누락 · 지각 20분");
        // 자정을 넘기는 종료 시각은 26:00 처럼 내려준다
        Shift night = shift("n", a, D, 22, 2);
        assertThat(AttendanceService.row(night, null, D.plusDays(1).atTime(2, 0)))
                .extracting(AttendanceDto.Row::end, AttendanceDto.Row::status).containsExactly("26:00", "BEFORE");
    }

    // ---------------------------------------------------------------- 사장님

    @Test
    void todayListsTodaysConfirmedShiftsWithStatus() {
        at(9, 10).clockIn(a, "s1");
        assertThat(at(13, 30).today(1L))
                .extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::staffName, AttendanceDto.Row::status, AttendanceDto.Row::lateMinutes)
                .containsExactly(tuple("s1", "가", "WORKING", 10), tuple("s2", "나", "NO_SHOW", 0), tuple("late", "가", "BEFORE", 0));
        assertThat(at(13, 30).today(99L)).isEmpty(); // 매장이 아직 없는 계정
    }

    @Test
    void monthListsShiftsUpToTodayWithTotals() {
        schedule.addShift(shift("future", b, D.plusDays(1), 9, 13));
        schedule.addShift(shift("past", b, D.minusDays(1), 9, 13));
        at(9, 10).clockIn(a, "s1");
        at(13, 0).clockOut(a, "s1");

        AttendanceDto.Month got = at(23, 0).month(1L, 2L);
        assertThat(got.month()).isEqualTo("2027-01");
        assertThat(got.rows()).extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::statusText, AttendanceDto.Row::workedMinutes)
                .containsExactly(tuple("past", "미출근", null), tuple("s1", "지각 10분", 230), tuple("s2", "미출근", null),
                        tuple("late", "출근 전", null));
        assertThat(got.totals()).containsExactly(new AttendanceDto.Total(1L, "가", 1, 0, 230), new AttendanceDto.Total(2L, "나", 0, 2, 0));
    }

    @Test
    void monthIsScopedToTheOwnersStore() {
        assertThat(status(catchThrowable(() -> at(9, 0).month(1L, 3L)))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(status(catchThrowable(() -> at(9, 0).month(99L, 2L)))).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void todayKeepsYesterdaysShiftThatIsStillWorkingAfterMidnight() {
        schedule.addShift(shift("night", b, D, 22, 2));
        at(22, 0).clockIn(b, "night");
        // 다음 날 00:30: 오늘 근무는 없고, 어제 근무 중 "근무 중"인 것만 남는다(미출근·출근 전이던 어제 근무는 빠진다)
        assertThat(at(D.plusDays(1).atTime(0, 30)).today(1L))
                .extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::date, AttendanceDto.Row::status)
                .containsExactly(tuple("night", "2027-01-12", "WORKING"));
        // 퇴근을 누를 수 있는 시간이 지나면(02:00 + 6시간) 빠진다
        assertThat(at(D.plusDays(1).atTime(8, 1)).today(1L)).isEmpty();
    }

    @Test
    void todayOnTheFirstLooksInLastMonthsConfirmedSchedule() {
        LocalDate last = LocalDate.of(2027, 1, 31);
        schedule.addShift(shift("eom", b, last, 22, 2));
        at(last.atTime(22, 0)).clockIn(b, "eom");
        // 2/1 00:30: 2월 근무표는 없고 어제 근무는 1월 확정본에 있다
        assertThat(at(LocalDate.of(2027, 2, 1).atTime(0, 30)).today(1L))
                .extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::status).containsExactly(tuple("eom", "WORKING"));
    }

    // ---------------------------------------------------------------- 출근 뒤 옮겨진 근무

    @Test
    void aShiftMovedAfterClockInKeepsItsRecord() {
        at(9, 0).clockIn(b, "s2");
        // 사장님이 그 근무를 08:45 시작으로 고쳤다(근무 id 도 바뀔 수 있다)
        s2.setId("s2-new");
        s2.setStartTime(LocalTime.of(8, 45));

        // 한 줄뿐이고 근무표에 없는 기록은 없다. 지각은 지금 계획 시각으로 따진다
        AttendanceDto.Month got = at(12, 0).month(1L, 2L);
        assertThat(got.rows()).extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::start, AttendanceDto.Row::clockIn,
                        AttendanceDto.Row::statusText, AttendanceDto.Row::lateMinutes)
                .containsExactly(tuple("s2-new", "08:45", "09:00", "근무 중 · 지각 15분", 15), tuple("s1", "09:00", null, "출근 전", 0),
                        tuple("late", "22:00", null, "출근 전", 0));
        assertThat(at(12, 0).today(1L).get(0)).extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::id, AttendanceDto.Row::status)
                .containsExactly("s2-new", 1L, "WORKING");
        assertThat(at(12, 0).mine(b)).containsExactly(new AttendanceDto.Mine("s2-new", "2027-01-12", "09:00", null));
        // 읽기만 해서는 저장된 계획 시각을 고치지 않는다
        assertThat(saved.get(0).getPlannedStart()).isEqualTo(LocalTime.of(9, 0));

        // 다시 출근을 눌러도 새 기록이 생기지 않고, 퇴근이 되며 그때 키가 지금 근무에 맞춰진다
        assertThat(at(12, 0).clockIn(b, "s2-new").clockIn()).isEqualTo("09:00");
        assertThat(at(13, 5).clockOut(b, "s2-new")).isEqualTo(new AttendanceDto.Mine("s2-new", "2027-01-12", "09:00", "13:05"));
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getPlannedStart()).isEqualTo(LocalTime.of(8, 45));
        assertThat(saved.get(0).getPlannedEnd()).isEqualTo(LocalTime.of(13, 0));
    }

    @Test
    void theOwnerCorrectsOrClearsTheRecordOfAMovedShift() {
        at(9, 0).clockIn(b, "s2");
        s2.setStartTime(LocalTime.of(9, 30));
        s2.setEndTime(LocalTime.of(13, 30));

        // 화면은 지금 계획 시작(09:30)으로 가리킨다
        AttendanceDto.Row got = at(15, 0).save(1L, edit(b, D, "09:30", "09:30", "13:30"));
        assertThat(got).extracting(AttendanceDto.Row::id, AttendanceDto.Row::shiftId, AttendanceDto.Row::statusText, AttendanceDto.Row::edited)
                .containsExactly(1L, "s2", "정상", true);
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getPlannedStart()).isEqualTo(LocalTime.of(9, 30));
        assertThat(saved.get(0).getPlannedEnd()).isEqualTo(LocalTime.of(13, 30));

        // 다시 옮긴 뒤 옛 시작(09:30)으로 가리켜도 같은 줄이다
        s2.setStartTime(LocalTime.of(10, 0));
        assertThat(at(15, 0).save(1L, edit(b, D, "09:30", "10:00", "13:30")))
                .extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::start, AttendanceDto.Row::status).containsExactly("s2", "10:00", "DONE");
        assertThat(saved.get(0).getPlannedStart()).isEqualTo(LocalTime.of(10, 0));

        // 지우기는 줄의 기록 id 로 한다
        s2.setStartTime(LocalTime.of(10, 30));
        Long id = at(15, 0).month(1L, 2L).rows().stream().filter(r -> "s2".equals(r.shiftId())).findFirst().orElseThrow().id();
        at(15, 0).delete(1L, id);
        assertThat(saved).isEmpty();
    }

    @Test
    void aRecordIsNotReattachedWhenItIsAmbiguous() {
        // 가 는 그날 근무가 둘(s1, late)이다. s1 에 출근한 뒤 s1 이 옮겨지면 기록 없는 근무가 둘이라 어느 것인지 알 수 없다
        at(9, 0).clockIn(a, "s1");
        s1.setStartTime(LocalTime.of(9, 30));
        assertThat(at(12, 0).month(1L, 2L).rows()).extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::start, AttendanceDto.Row::status)
                .containsExactly(tuple(null, "09:00", "ORPHAN"), tuple("s2", "09:00", "BEFORE"), tuple("s1", "09:30", "BEFORE"),
                        tuple("late", "22:00", "BEFORE"));
        assertThat(status(catchThrowable(() -> at(13, 0).clockOut(a, "s1")))).isEqualTo(HttpStatus.BAD_REQUEST);

        // 기록도 둘, 옮겨진 근무도 둘
        at(22, 0).clockIn(a, "late");
        late.setStartTime(LocalTime.of(22, 30));
        assertThat(at(23, 0).month(1L, 2L).rows()).extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::status)
                .containsExactly(tuple(null, "ORPHAN"), tuple("s2", "NO_SHOW"), tuple("s1", "NO_SHOW"), tuple(null, "ORPHAN"), tuple("late", "BEFORE"));
        assertThat(saved).extracting(Attendance::getPlannedStart).containsExactly(LocalTime.of(9, 0), LocalTime.of(22, 0));
    }

    @Test
    void aRecordOfADeletedShiftIsNotAttachedToAnotherShiftOfThatDay() {
        // 가 는 s1(09:00)에 출근했고 그 근무가 지워졌다. 남은 근무(late 22:00)는 시간이 겹치지 않으니 그 기록의 것이 아니다
        at(9, 0).clockIn(a, "s1");
        schedule.getShifts().remove(s1);
        assertThat(at(12, 0).month(1L, 2L).rows()).extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::start, AttendanceDto.Row::status)
                .contains(tuple(null, "09:00", "ORPHAN"), tuple("late", "22:00", "BEFORE"));
        // 밤 근무에는 새로 출근할 수 있다
        assertThat(at(22, 0).clockIn(a, "late").clockIn()).isEqualTo("22:00");
        assertThat(saved).hasSize(2);
    }

    @Test
    void aRecordWhoseShiftWasDeletedStaysAsAnOrphan() {
        at(9, 0).clockIn(b, "s2");
        at(13, 0).clockOut(b, "s2");
        // 근무가 통째로 지워졌다: 그 사람의 그날 근무가 없으니 이어 붙일 곳이 없다
        schedule.getShifts().remove(s2);

        AttendanceDto.Month got = at(23, 0).month(1L, 2L);
        assertThat(got.rows()).extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::start, AttendanceDto.Row::end,
                        AttendanceDto.Row::status, AttendanceDto.Row::statusText)
                .contains(tuple(null, "09:00", "13:00", "ORPHAN", "근무표에 없는 기록"));
        // 실제로 일한 시간은 합계에 남는다
        assertThat(got.totals()).contains(new AttendanceDto.Total(2L, "나", 0, 0, 240));

        // 기록은 남고, 사장님이 고치거나 지울 수 있다
        AttendanceDto.Row fixed = at(23, 0).save(1L, edit(b, D, "09:00", "09:00", "12:30"));
        assertThat(fixed).extracting(AttendanceDto.Row::status, AttendanceDto.Row::workedMinutes, AttendanceDto.Row::edited)
                .containsExactly("ORPHAN", 210, true);
        assertThat(saved.get(0).getPlannedStart()).isEqualTo(LocalTime.of(9, 0));
    }

    @Test
    void theOwnerEntersTimesForANoShowRow() {
        AttendanceDto.Row got = at(15, 0).save(1L, edit(b, D, "09:00", "09:10", "13:00"));
        assertThat(got).extracting(AttendanceDto.Row::shiftId, AttendanceDto.Row::clockIn, AttendanceDto.Row::clockOut,
                        AttendanceDto.Row::workedMinutes, AttendanceDto.Row::statusText, AttendanceDto.Row::edited)
                .containsExactly("s2", "09:10", "13:00", 230, "지각 10분", true);
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getStoreId()).isEqualTo(7L);
        assertThat(saved.get(0).getPlannedEnd()).isEqualTo(LocalTime.of(13, 0));

        // 다시 고치면 같은 줄이 바뀐다. 퇴근은 비울 수 있다
        assertThat(at(15, 0).save(1L, edit(b, D, "09:00", "09:00", "")).statusText()).isEqualTo("근무 중");
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getClockOut()).isNull();
    }

    @Test
    void theOwnerCorrectsAWorkersRecordAndItIsMarkedEdited() {
        at(9, 20).clockIn(a, "s1");
        AttendanceDto.Row got = at(15, 0).save(1L, edit(a, D, "09:00", "09:00", "13:00"));
        assertThat(got).extracting(AttendanceDto.Row::statusText, AttendanceDto.Row::edited).containsExactly("정상", true);
        assertThat(saved).hasSize(1);
        // 알바생은 고친 뒤에도 다시 누를 수 없다
        assertThat(at(15, 0).clockIn(a, "s1").clockIn()).isEqualTo("09:00");
    }

    @Test
    void ownerTimesMustBeInOrderInsideTheDayAndNotInTheFuture() {
        // 퇴근이 출근보다 이르면 다음 날 그 시각인데 06:00 을 넘는다
        assertThat(status(catchThrowable(() -> at(15, 0).save(1L, edit(b, D, "09:00", "09:00", "08:00"))))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(catchThrowable(() -> at(15, 0).save(1L, edit(b, D, "09:00", "09:00", "09:00"))))).isEqualTo(HttpStatus.BAD_REQUEST);
        // 아직 오지 않은 시각, 아직 오지 않은 날
        assertThat(status(catchThrowable(() -> at(12, 0).save(1L, edit(b, D, "09:00", "09:00", "13:00"))))).isEqualTo(HttpStatus.BAD_REQUEST);
        schedule.addShift(shift("future", b, D.plusDays(1), 9, 13));
        assertThat(status(catchThrowable(() -> at(15, 0).save(1L, edit(b, D.plusDays(1), "09:00", "09:00", null))))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(saved).isEmpty();
    }

    @Test
    void ownerTimesAfterMidnightBelongToTheNextDay() {
        Shift night = shift("night", b, D, 22, 2);
        schedule.addShift(night);
        LocalDateTime noon = D.plusDays(1).atTime(12, 0);
        // 22시 근무에 00:10 출근은 다음 날 00:10, 02:05 퇴근도 다음 날
        AttendanceDto.Row got = at(noon).save(1L, edit(b, D, "22:00", "00:10", "02:05"));
        assertThat(saved.get(0).getClockIn()).isEqualTo(D.plusDays(1).atTime(0, 10));
        assertThat(saved.get(0).getClockOut()).isEqualTo(D.plusDays(1).atTime(2, 5));
        assertThat(got).extracting(AttendanceDto.Row::lateMinutes, AttendanceDto.Row::workedMinutes).containsExactly(130, 115);

        // 보통 근무: 21:50 출근은 그날, 00:30 퇴근은 다음 날
        at(noon).save(1L, edit(b, D, "22:00", "21:50", "00:30"));
        assertThat(saved.get(0).getClockIn()).isEqualTo(D.atTime(21, 50));
        assertThat(saved.get(0).getClockOut()).isEqualTo(D.plusDays(1).atTime(0, 30));
        // 다음 날 06:00 까지
        assertThat(at(noon).save(1L, edit(b, D, "22:00", "21:50", "06:00")).workedMinutes()).isEqualTo(490);
        assertThat(status(catchThrowable(() -> at(noon).save(1L, edit(b, D, "22:00", "21:50", "06:01"))))).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void ownerWritesAreScopedToTheStore() {
        // 다른 매장의 구성원, 근무도 기록도 없는 시각
        assertThat(status(catchThrowable(() -> at(15, 0).save(1L, new AttendanceDto.SaveRequest(9L, D, "09:00", "09:00", null))))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(status(catchThrowable(() -> at(15, 0).save(1L, edit(b, D, "10:00", "10:00", null))))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(status(catchThrowable(() -> at(15, 0).save(99L, edit(b, D, "09:00", "09:00", null))))).isEqualTo(HttpStatus.NOT_FOUND);

        at(9, 0).clockIn(a, "s1");
        Store other = new Store();
        other.setId(8L);
        when(stores.findFirstByUserIdOrderByIdAsc(5L)).thenReturn(Optional.of(other));
        assertThat(status(catchThrowable(() -> at(15, 0).delete(5L, 1L)))).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(saved).hasSize(1);

        at(15, 0).delete(1L, 1L);
        assertThat(saved).isEmpty();
        // 지운 뒤 그 줄은 다시 미출근이고, 알바생이 창 안이면 다시 누를 수 있다
        assertThat(at(15, 0).today(1L).get(0).status()).isEqualTo("NO_SHOW");
    }

    // ---------------------------------------------------------------- 지울 때

    @Test
    void recordsGoWithTheirWorkerButStayWhenTheyRetire() {
        when(schedules.findByStoreIdOrderByTargetYearMonthDesc(7L)).thenReturn(List.of(schedule));
        StaffService staff = new StaffService(new CurrentStore(stores), workers, mock(WorkerAvailabilityRepository.class), mock(StoreService.class),
                shifts, schedules, mock(ReportService.class), mock(ScheduleChangeRepository.class),
                mock(CoverRequestRepository.class), records);
        staff.retire(1L, 2L);
        verify(records, org.mockito.Mockito.never()).deleteByWorkerId(anyLong());
        staff.delete(1L, 1L);
        verify(records).deleteByWorkerId(1L);
    }

    @Test
    void recordsGoWithTheAccount() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
        User user = new User();
        user.setId(1L);
        user.setPasswordHash(encoder.encode("password"));
        UserRepository users = mock(UserRepository.class);
        when(users.findById(1L)).thenReturn(Optional.of(user));
        @SuppressWarnings("unchecked")
        ObjectProvider<org.springframework.mail.javamail.JavaMailSender> mail = mock(ObjectProvider.class);
        AccountService account = new AccountService(users, mock(RefreshTokenRepository.class), mock(PasswordResetTokenRepository.class),
                mock(EmailVerificationTokenRepository.class), stores, schedules, mock(TemplateRepository.class), workers,
                mock(CoverRequestRepository.class), records, encoder, new LoginThrottle(), new com.example.autoschedule.auth.jwt.JwtProvider("0123456789abcdef0123456789abcdef0123456789", 1800), mail, "", "", "", "https://example.test");
        when(stores.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(store));
        account.delete(1L, "password");
        verify(records).deleteByStoreId(7L);
    }

    @Test
    void clockedOutIsTrueOnlyOnceTheShiftHasAClockOut() {
        assertThat(at(9, 0).clockedOut(s1)).isFalse();
        at(9, 0).clockIn(a, "s1");
        assertThat(at(10, 0).clockedOut(s1)).isFalse();
        at(13, 0).clockOut(a, "s1");
        assertThat(at(13, 5).clockedOut(s1)).isTrue();
        assertThat(at(13, 5).clockedOut(late)).isFalse();
    }
}
