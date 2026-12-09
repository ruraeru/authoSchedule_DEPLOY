package com.example.autoschedule.service;

import com.example.autoschedule.ai.AiContext;
import com.example.autoschedule.ai.AiContext.StaffInfo;
import com.example.autoschedule.ai.AiPromptBuilder;
import com.example.autoschedule.ai.AiSchedulePipeline.AcceptedLine;
import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.example.autoschedule.service.RuleScheduleGeneratorTest.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 달별 가능 파트 표: 그 달에는 기본 표 대신 쓰이고, 다른 달은 기본 표, 휴무 요청은 언제나 우선. 2026-11-02 는 월요일. */
class MonthAvailabilityGenerationTest {

    /** 쓰기용 매장 조회(findLocked)는 요청 안에서만 된다: 헤더 없는 요청을 둔다 */
    @BeforeEach
    void request() {
        CurrentStoreTest.header(null);
    }

    @AfterEach
    void clearRequest() {
        org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
    }

    static final YearMonth DEC = YearMonth.of(2026, 12);

    /** 기본은 매일 오픈(1), month 에는 매일 마감(3)만 */
    static StaffInfo closeIn(YearMonth month, LocalDate... off) {
        return new StaffInfo(1, "알바1", false, false, 10_000, null, null, null, null, days(1L), Map.of(),
                Set.of(off), Map.of(month, days(3L)));
    }

    static AiContext nov(StaffInfo staff) {
        return standard(List.of(staff), Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);
    }

    @Test
    void resolverReplacesTheDefaultTableOnlyInThatMonth() {
        PartTables t = new PartTables(days(1L), Map.of(NOV, only(Weekday.MON, 3L)));
        assertThat(t.on(LocalDate.of(2026, 11, 2))).containsExactly(3L);  // 11월 월요일: 달 표
        assertThat(t.on(LocalDate.of(2026, 11, 3))).isEmpty();            // 달 표에 없는 요일은 기본으로 돌아가지 않는다
        assertThat(t.on(LocalDate.of(2026, 12, 1))).containsExactly(1L);  // 다른 달: 기본 표
        assertThat(new PartTables(days(1L), Map.of(NOV, Map.of())).on(LocalDate.of(2026, 11, 2))).isEmpty(); // 빈 달 표 = 그 달 불가
    }

    @Test
    void generatorUsesTheMonthTableAndIgnoresTheDefaultForThatMonth() {
        List<AcceptedLine> lines = RuleScheduleGenerator.generate(nov(closeIn(NOV))).lines();
        assertThat(lines).hasSize(NOV.lengthOfMonth());
        assertThat(lines).allMatch(l -> l.partId() == 3L);
    }

    @Test
    void anotherMonthStillUsesTheDefault() {
        List<AcceptedLine> lines = RuleScheduleGenerator.generate(nov(closeIn(DEC))).lines();
        assertThat(lines).hasSize(NOV.lengthOfMonth());
        assertThat(lines).allMatch(l -> l.partId() == 1L);
    }

    @Test
    void daysOffStillWinOverTheMonthTable() {
        LocalDate off = LocalDate.of(2026, 11, 3);
        List<AcceptedLine> lines = RuleScheduleGenerator.generate(nov(closeIn(NOV, off))).lines();
        assertThat(lines).hasSize(NOV.lengthOfMonth() - 1);
        assertThat(lines).noneMatch(l -> l.date().equals(off));
    }

    @Test
    void aiPromptListsTheMonthTable() {
        var staffIn = AiPromptBuilder.buildInput(nov(closeIn(NOV))).staff().get(0);
        assertThat(staffIn.availableParts().get("MON")).containsExactly("3");
        assertThat(AiPromptBuilder.buildInput(nov(closeIn(DEC))).staff().get(0).availableParts().get("MON")).containsExactly("1");
    }

    @Test
    void storedRowsBecomeTablesAndAMonthWithOnlyItsMarkerMeansNothingThatMonth() {
        Worker w = worker(1L);
        Part open = part(10L, 8, 12);
        Part close = part(11L, 17, 22);
        WorkerAvailability base = new WorkerAvailability();
        base.setWorker(w);
        base.setDayOfWeek(Weekday.MON);
        base.setPart(open);

        PartTables t = PartTables.of(List.of(base), List.of(
                new WorkerMonthAvailability(w, "2026-11", null, null),
                new WorkerMonthAvailability(w, "2026-11", Weekday.MON, close),
                new WorkerMonthAvailability(w, "2026-12", null, null))).get(1L); // 12월은 파트가 지워져 표식만 남은 달

        assertThat(t.on(LocalDate.of(2026, 11, 2))).containsExactly(11L);
        assertThat(t.on(LocalDate.of(2026, 12, 7))).isEmpty();
        assertThat(t.on(LocalDate.of(2027, 1, 4))).containsExactly(10L);
    }

    @Test
    void prefillFillsPartTimersFromTheMonthTable() {
        StoreRepository stores = mock(StoreRepository.class);
        ScheduleRepository schedules = mock(ScheduleRepository.class);
        WorkerRepository workers = mock(WorkerRepository.class);
        WorkerAvailabilityRepository availability = mock(WorkerAvailabilityRepository.class);
        ScheduleService service = new ScheduleService(new CurrentStore(stores), schedules, mock(ShiftRepository.class), workers,
                mock(PartRepository.class), availability, new ReportService(new CurrentStore(stores), schedules, workers));
        Store store = new Store();
        store.setId(7L);
        store.setScale(Store.Scale.UNDER_5);
        Worker w = worker(1L);
        w.getDaysOff().add(LocalDate.of(2026, 11, 9));
        Part open = part(10L, 8, 12);
        Part close = part(11L, 17, 22);
        store.getParts().addAll(List.of(open, close));
        WorkerAvailability base = new WorkerAvailability();
        base.setWorker(w);
        base.setDayOfWeek(Weekday.MON);
        base.setPart(open);
        when(stores.findFirstWithLockByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(store));
        when(workers.findByStoreIdAndRetiredAtIsNullOrderById(7L)).thenReturn(List.of(w));
        when(workers.findByStoreIdOrderById(7L)).thenReturn(List.of(w));
        when(availability.findByWorkerIdIn(any())).thenReturn(List.of(base));
        when(availability.findMonthRowsByWorkerIdIn(any())).thenReturn(List.of(
                new WorkerMonthAvailability(w, "2026-11", null, null),
                new WorkerMonthAvailability(w, "2026-11", Weekday.MON, close)));
        when(schedules.save(any(Schedule.class))).thenAnswer(i -> i.getArgument(0));

        for (String month : List.of("2026-11-01", "2026-12-01")) {
            ScheduleDto.CreateRequest req = new ScheduleDto.CreateRequest();
            req.setPeriodStart(LocalDate.parse(month));
            req.setPrefillFixed(true);
            service.create(1L, req);
        }

        ArgumentCaptor<Schedule> saved = ArgumentCaptor.forClass(Schedule.class);
        verify(schedules, org.mockito.Mockito.times(2)).save(saved.capture());
        Schedule november = saved.getAllValues().get(0);
        // 11월 월요일(2, 9, 16, 23, 30) 중 휴무 요청일 9일을 뺀 4일, 달 표의 마감으로
        assertThat(november.getShifts()).extracting(Shift::getWorkDate).containsExactlyInAnyOrder(
                LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 30));
        assertThat(november.getShifts()).allMatch(s -> s.getPart() == close);
        // 12월은 달 표가 없어 기본 표의 오픈으로
        assertThat(saved.getAllValues().get(1).getShifts()).hasSize(4).allMatch(s -> s.getPart() == open);
    }

    static Worker worker(long id) {
        Worker w = new Worker();
        w.setId(id);
        w.setName("알바" + id);
        w.setEmploymentType(Worker.EmploymentType.PART_TIME);
        w.setHourlyWage(10_000);
        return w;
    }

    static Part part(long id, int start, int end) {
        Part p = new Part();
        p.setId(id);
        p.setName("파트" + id);
        p.setStartTime(LocalTime.of(start, 0));
        p.setEndTime(LocalTime.of(end, 0));
        return p;
    }
}
