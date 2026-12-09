package com.example.autoschedule.service;

import com.example.autoschedule.ai.AiContext;
import com.example.autoschedule.ai.AiContext.*;
import com.example.autoschedule.ai.AiSchedulePipeline.AcceptedLine;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Shift;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Weekday;
import com.example.autoschedule.service.RuleScheduleGenerator.Gap;
import com.example.autoschedule.service.RuleScheduleGenerator.Result;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class RuleScheduleGeneratorTest {

    static final YearMonth NOV = YearMonth.of(2026, 11); // 11/1 is a Sunday
    static final PartInfo OPEN = new PartInfo(1, "오픈", 480, 720, 30);    // net 3.5h
    static final PartInfo MID = new PartInfo(2, "미들", 720, 1020, 30);    // net 4.5h
    static final PartInfo CLOSE = new PartInfo(3, "마감", 1020, 1320, 30); // net 4.5h

    static Map<Weekday, List<Long>> days(Long... partIds) {
        Map<Weekday, List<Long>> m = new EnumMap<>(Weekday.class);
        for (Weekday d : Weekday.values()) m.put(d, List.of(partIds));
        return m;
    }

    static Map<Weekday, List<Long>> only(Weekday d, Long... partIds) {
        Map<Weekday, List<Long>> m = new EnumMap<>(Weekday.class);
        m.put(d, List.of(partIds));
        return m;
    }

    static StaffInfo pt(long id, int wage, boolean minor, Map<Weekday, List<Long>> parts, LocalDate... off) {
        return new StaffInfo(id, "알바" + id, false, minor, wage, null, null, null, null, parts, Map.of(),
                Set.of(off));
    }

    static StaffInfo ft(long id, Map<Weekday, int[]> fixed, LocalDate... off) {
        return new StaffInfo(id, "직원" + id, true, false, 12_000, null, 40, null, null, Map.of(), fixed, Set.of(off));
    }

    static Map<Weekday, DayHours> openAllDays() {
        Map<Weekday, DayHours> m = new EnumMap<>(Weekday.class);
        for (Weekday d : Weekday.values()) m.put(d, new DayHours(480, 1320));
        return m;
    }

    static List<DemandInfo> demand(int required, PartInfo... parts) {
        List<DemandInfo> out = new ArrayList<>();
        for (Weekday d : Weekday.values()) {
            for (PartInfo p : parts) out.add(new DemandInfo(d, p.startMin(), p.endMin(), required));
        }
        return out;
    }

    static AiContext ctx(List<StaffInfo> staff, List<PartInfo> parts, Map<Weekday, DayHours> hours,
                         List<DemandInfo> demand, Schedule.WeeklyHolidayPay pay, Schedule.Priority priority) {
        Map<Long, StaffInfo> s = new LinkedHashMap<>();
        staff.forEach(x -> s.put(x.id(), x));
        Map<Long, PartInfo> p = new LinkedHashMap<>();
        parts.forEach(x -> p.put(x.id(), x));
        return new AiContext(1L, Store.Scale.OVER_5, NOV, s, p, hours, demand, pay, priority, false);
    }

    static AiContext standard(List<StaffInfo> staff, Schedule.WeeklyHolidayPay pay, Schedule.Priority priority) {
        return ctx(staff, List.of(OPEN, MID, CLOSE), openAllDays(), demand(1, OPEN, MID, CLOSE), pay, priority);
    }

    static List<StaffInfo> crew(int n, int wage) {
        List<StaffInfo> out = new ArrayList<>();
        for (int i = 1; i <= n; i++) out.add(pt(i, wage, false, days(1L, 2L, 3L)));
        return out;
    }

    static List<WorkBlock> blocks(AiContext ctx, Result r) {
        List<WorkBlock> out = new ArrayList<>();
        int i = 0;
        for (AcceptedLine l : r.lines()) {
            StaffInfo st = ctx.staff().get(l.staffId());
            PartInfo part = l.partId() == null ? null : ctx.parts().get(l.partId());
            int brk = BreakCalculator.resolve(l.endMin() - l.startMin(), 0, part == null ? null : part.breakMinutes());
            out.add(new WorkBlock("g" + i++, st.id(), st.name(), st.minor(), l.date(), l.startMin(), l.endMin(), brk,
                    Shift.Status.NORMAL));
        }
        return out;
    }

    static int net(AiContext ctx, AcceptedLine l) {
        PartInfo part = l.partId() == null ? null : ctx.parts().get(l.partId());
        return l.endMin() - l.startMin()
                - BreakCalculator.resolve(l.endMin() - l.startMin(), 0, part == null ? null : part.breakMinutes());
    }

    static Map<Long, Integer> hoursByWorker(AiContext ctx, Result r) {
        Map<Long, Integer> m = new TreeMap<>();
        ctx.staff().keySet().forEach(id -> m.put(id, 0));
        r.lines().forEach(l -> m.merge(l.staffId(), net(ctx, l), Integer::sum));
        return m;
    }

    /** worker -> Monday -> net minutes */
    static Map<Long, Map<LocalDate, Integer>> weekly(AiContext ctx, Result r) {
        Map<Long, Map<LocalDate, Integer>> m = new HashMap<>();
        for (AcceptedLine l : r.lines()) {
            m.computeIfAbsent(l.staffId(), k -> new TreeMap<>())
                    .merge(l.date().with(DayOfWeek.MONDAY), net(ctx, l), Integer::sum);
        }
        return m;
    }

    static long cost(AiContext ctx, Result r) {
        return r.lines().stream().mapToLong(l -> ctx.staff().get(l.staffId()).hourlyWage() * (long) net(ctx, l)).sum();
    }

    static void assertValid(AiContext ctx, Result r) {
        assertThat(ShiftValidator.collect(blocks(ctx, r))).isEmpty();
    }

    @Test
    void meetsRequiredHeadcountWhenEnoughPeopleAreAvailable() {
        List<DemandInfo> demand = new ArrayList<>(demand(1, OPEN, MID));
        for (Weekday d : Weekday.values()) demand.add(new DemandInfo(d, CLOSE.startMin(), CLOSE.endMin(), 2));
        AiContext c = ctx(crew(8, 10_000), List.of(OPEN, MID, CLOSE), openAllDays(), demand,
                Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);

        Result r = RuleScheduleGenerator.generate(c);

        assertThat(r.gaps()).isEmpty();
        assertThat(r.unfilledCount()).isZero();
        Map<String, Long> perSlot = r.lines().stream()
                .collect(Collectors.groupingBy(l -> l.date() + "|" + l.partId(), Collectors.counting()));
        for (int d = 1; d <= 30; d++) {
            LocalDate date = NOV.atDay(d);
            assertThat(perSlot.get(date + "|1")).isEqualTo(1);
            assertThat(perSlot.get(date + "|2")).isEqualTo(1);
            assertThat(perSlot.get(date + "|3")).isEqualTo(2);
        }
        assertValid(c, r);
    }

    @Test
    void requiredHeadcountFollowsWeekdayDemand() {
        List<DemandInfo> demand = new ArrayList<>();
        for (Weekday d : Weekday.values()) {
            int req = d == Weekday.SAT || d == Weekday.SUN ? 2 : 1;
            demand.add(new DemandInfo(d, OPEN.startMin(), OPEN.endMin(), req));
        }
        AiContext c = ctx(crew(6, 10_000), List.of(OPEN), openAllDays(), demand, Schedule.WeeklyHolidayPay.ALLOW,
                Schedule.Priority.FAIRNESS);

        Result r = RuleScheduleGenerator.generate(c);

        assertThat(r.lines().stream().filter(l -> l.date().equals(LocalDate.of(2026, 11, 7))).count()).isEqualTo(2);
        assertThat(r.lines().stream().filter(l -> l.date().equals(LocalDate.of(2026, 11, 9))).count()).isEqualTo(1);
        assertThat(r.gaps()).isEmpty();
    }

    @Test
    void closedDaysAndPartsOutsideStoreHoursAreNotStaffedOrCounted() {
        Map<Weekday, DayHours> hours = openAllDays();
        hours.remove(Weekday.SUN);
        hours.put(Weekday.SAT, new DayHours(600, 1320)); // 오픈(08:00) 은 토요일 영업 전
        AiContext c = ctx(crew(8, 10_000), List.of(OPEN, MID, CLOSE), hours, demand(1, OPEN, MID, CLOSE),
                Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);

        Result r = RuleScheduleGenerator.generate(c);

        assertThat(r.lines()).noneMatch(l -> l.date().getDayOfWeek() == DayOfWeek.SUNDAY);
        assertThat(r.lines()).noneMatch(l -> l.date().getDayOfWeek() == DayOfWeek.SATURDAY && l.partId() == 1L);
        assertThat(r.gaps()).isEmpty();
    }

    @Test
    void neverPlacesAnyoneOnADayOffRequest() {
        LocalDate off = LocalDate.of(2026, 11, 10);
        List<StaffInfo> staff = new ArrayList<>(crew(5, 10_000));
        staff.set(0, pt(1, 10_000, false, days(1L, 2L, 3L), off));
        AiContext c = standard(staff, Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);

        Result r = RuleScheduleGenerator.generate(c);

        assertThat(r.lines()).noneMatch(l -> l.staffId() == 1L && l.date().equals(off));
        assertThat(r.gaps()).isEmpty();
        assertValid(c, r);
    }

    @Test
    void minorNeverWorksPastTenOrOverDailyAndWeeklyLimits() {
        PartInfo day = new PartInfo(1, "낮", 540, 960, 30);   // 09:00-16:00, net 6.5h
        PartInfo night = new PartInfo(2, "밤", 960, 1380, 30); // 16:00-23:00
        AiContext c = ctx(List.of(pt(1, 10_000, true, days(1L, 2L))), List.of(day, night), openAllDays(),
                demand(1, day, night), Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);
        Map<Weekday, DayHours> late = new EnumMap<>(Weekday.class);
        for (Weekday d : Weekday.values()) late.put(d, new DayHours(480, 1440));
        c = new AiContext(c.storeId(), c.scale(), c.month(), c.staff(), c.parts(), late, c.demand(),
                c.weeklyHolidayPay(), c.priority(), false);

        Result r = RuleScheduleGenerator.generate(c);

        assertThat(r.lines()).isNotEmpty().noneMatch(l -> l.endMin() > 22 * 60);
        weekly(c, r).get(1L).values().forEach(m -> assertThat(m).isLessThanOrEqualTo(35 * 60));
        assertThat(weekly(c, r).get(1L).values()).anyMatch(m -> m > 30 * 60); // 한도 직전까지는 채운다
        assertThat(r.unfilledCount()).isPositive();
        assertValid(c, r);
    }

    @Test
    void minimizeKeepsEveryoneUnderFifteenHoursWhenTheRosterAllowsAndAllowDoesNot() {
        List<StaffInfo> staff = new ArrayList<>();
        for (int i = 1; i <= 10; i++) staff.add(pt(i, 9_000 + i * 100, false, days(1L, 2L, 3L)));

        AiContext minimize = standard(staff, Schedule.WeeklyHolidayPay.MINIMIZE, Schedule.Priority.COST_SAVING);
        Result kept = RuleScheduleGenerator.generate(minimize);
        assertThat(kept.gaps()).isEmpty();
        weekly(minimize, kept).values().forEach(w -> w.values().forEach(m -> assertThat(m).isLessThan(15 * 60)));
        assertValid(minimize, kept);

        AiContext allow = standard(staff, Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.COST_SAVING);
        Result free = RuleScheduleGenerator.generate(allow);
        assertThat(weekly(allow, free).values().stream().flatMap(w -> w.values().stream()))
                .anyMatch(m -> m >= 15 * 60);
    }

    @Test
    void minimizeStillFillsTheSlotAndPrefersSomeoneAlreadyOverTheLine() {
        // 한 명뿐이면 15시간을 넘겨도 빈 칸을 만들지 않는다. 둘이면 이미 넘은 사람에게 몰아 새로 넘는 사람을 만들지 않는다.
        AiContext one = standard(List.of(pt(1, 10_000, false, days(1L, 2L, 3L))),
                Schedule.WeeklyHolidayPay.MINIMIZE, Schedule.Priority.FAIRNESS);
        Result r1 = RuleScheduleGenerator.generate(one);
        assertThat(r1.lines().stream().filter(l -> l.date().equals(LocalDate.of(2026, 11, 3))).count())
                .isEqualTo(2); // 하루 8시간 한도 안에서 가능한 만큼

        PartInfo only = new PartInfo(1, "낮", 540, 840, 30); // 09:00-14:00 net 4.5h
        List<StaffInfo> two = List.of(pt(1, 10_000, false, days(1L)), pt(2, 10_000, false, days(1L)));
        AiContext c = ctx(two, List.of(only), openAllDays(), demand(1, only), Schedule.WeeklyHolidayPay.MINIMIZE,
                Schedule.Priority.FAIRNESS);
        Result r = RuleScheduleGenerator.generate(c);
        assertThat(r.gaps()).isEmpty();
        // 두 사람이 주 31.5시간을 나누면 한 명은 15시간을 넘을 수밖에 없지만, 둘 다 넘기지는 않는다
        Map<Long, Map<LocalDate, Integer>> w = weekly(c, r);
        for (int day : new int[]{2, 9, 16, 23}) {
            LocalDate monday = LocalDate.of(2026, 11, day);
            long overCount = w.values().stream().filter(m -> m.getOrDefault(monday, 0) >= 15 * 60).count();
            assertThat(overCount).as(monday + " 주").isLessThanOrEqualTo(1);
        }
        assertValid(c, r);
    }

    @Test
    void fairnessKeepsTheHoursSpreadSmall() {
        AiContext c = standard(crew(6, 10_000), Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);

        Result r = RuleScheduleGenerator.generate(c);

        Collection<Integer> hours = hoursByWorker(c, r).values();
        int spread = Collections.max(hours) - Collections.min(hours);
        assertThat(spread).isLessThanOrEqualTo(2 * 270);
        assertValid(c, r);
    }

    @Test
    void costSavingFillsCheapStaffFirst() {
        List<StaffInfo> staff = List.of(pt(1, 13_000, false, days(1L, 2L, 3L)), pt(2, 9_000, false, days(1L, 2L, 3L)),
                pt(3, 11_000, false, days(1L, 2L, 3L)));
        AiContext cheap = standard(staff, Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.COST_SAVING);
        AiContext fair = standard(staff, Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);

        Result rc = RuleScheduleGenerator.generate(cheap);
        Result rf = RuleScheduleGenerator.generate(fair);

        Map<Long, Integer> h = hoursByWorker(cheap, rc);
        assertThat(h.get(2L)).isGreaterThan(h.get(3L));
        assertThat(h.get(3L)).isGreaterThanOrEqualTo(h.get(1L));
        assertThat(cost(cheap, rc)).isLessThan(cost(fair, rf));
        assertValid(cheap, rc);
    }

    /** 같은 사람이 하루에 떨어진 두 근무(오픈 + 마감)를 서는 횟수 */
    static long splitDays(Result r) {
        Map<String, List<AcceptedLine>> byDay = r.lines().stream()
                .collect(Collectors.groupingBy(l -> l.staffId() + "|" + l.date()));
        return byDay.values().stream().filter(day -> day.size() > 1 && day.stream().noneMatch(a -> day.stream()
                .anyMatch(b -> a != b && (a.endMin() == b.startMin() || b.endMin() == a.startMin())))).count();
    }

    @Test
    void nobodyComesInTwiceADayWhileSomeoneElseCanTakeTheShift() {
        for (Schedule.WeeklyHolidayPay pay : Schedule.WeeklyHolidayPay.values()) {
            for (Schedule.Priority priority : Schedule.Priority.values()) {
                AiContext ctx = standard(crew(4, 11_000), pay, priority);
                Result r = RuleScheduleGenerator.generate(ctx);
                assertValid(ctx, r);
                assertThat(r.gaps()).isEmpty();
                assertThat(splitDays(r)).as(pay + "/" + priority).isZero();
            }
        }
    }

    @Test
    void twoPeopleCoverThreePartsWithoutASplitDay() {
        // 오픈+미들(실근무 8시간)을 한 사람이 이어 서고 마감을 다른 사람이 서면 된다. 미들+마감은 9시간이라 안 된다.
        AiContext ctx = standard(crew(2, 11_000), Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);
        ctx = ctx(List.of(pt(1, 11_000, false, only(Weekday.MON, 1L, 2L, 3L)), pt(2, 11_000, false, only(Weekday.MON, 1L, 2L, 3L))),
                List.of(OPEN, MID, CLOSE), Map.of(Weekday.MON, new DayHours(480, 1320)), ctx.demand(),
                Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);
        Result r = RuleScheduleGenerator.generate(ctx);
        assertValid(ctx, r);
        assertThat(r.gaps()).isEmpty();
        assertThat(splitDays(r)).isZero();
    }

    @Test
    void aSplitDayIsStillUsedWhenItIsTheOnlyWayToFillTheSlot() {
        // 혼자서 오픈과 마감만 가능: 비워 두는 것보다 하루 두 번 나오는 쪽을 택한다
        AiContext ctx = ctx(List.of(pt(1, 11_000, false, days(1L, 3L))), List.of(OPEN, CLOSE), openAllDays(),
                demand(1, OPEN, CLOSE), Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);
        Result r = RuleScheduleGenerator.generate(ctx);
        assertValid(ctx, r);
        assertThat(splitDays(r)).isPositive();
    }

    @Test
    void unfilledSlotsStayEmptyAndAreCounted() {
        AiContext c = ctx(List.of(pt(1, 10_000, false, only(Weekday.MON, 1L))), List.of(OPEN, MID, CLOSE),
                openAllDays(), demand(1, OPEN, MID, CLOSE), Schedule.WeeklyHolidayPay.ALLOW,
                Schedule.Priority.FAIRNESS);
        Result r = RuleScheduleGenerator.generate(c);
        assertThat(r.lines()).hasSize(5).allMatch(l -> l.date().getDayOfWeek() == DayOfWeek.MONDAY && l.partId() == 1L);
        assertThat(r.unfilledCount()).isEqualTo(30 * 3 - 5);
        assertThat(r.gaps()).anyMatch(g -> g.date().equals(LocalDate.of(2026, 11, 1)) && g.partName().equals("오픈"));
    }

    @Test
    void sameInputGivesSameOutput() {
        AiContext c = standard(crew(7, 10_000), Schedule.WeeklyHolidayPay.MINIMIZE, Schedule.Priority.FAIRNESS);
        assertThat(RuleScheduleGenerator.generate(c)).isEqualTo(RuleScheduleGenerator.generate(c));
    }

    @Test
    void fullTimersGetTheirFixedHoursAndOnesWithoutAreNamed() {
        Map<Weekday, int[]> fixed = new EnumMap<>(Weekday.class);
        fixed.put(Weekday.MON, new int[]{540, 1080});
        fixed.put(Weekday.TUE, new int[]{540, 1080});
        LocalDate off = LocalDate.of(2026, 11, 3); // 화요일
        List<StaffInfo> staff = new ArrayList<>(crew(5, 10_000));
        staff.add(ft(10, fixed, off));
        staff.add(ft(11, Map.of()));
        AiContext c = standard(staff, Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS);

        Result r = RuleScheduleGenerator.generate(c);

        List<AcceptedLine> mine = r.lines().stream().filter(l -> l.staffId() == 10L).toList();
        assertThat(mine).hasSize(8); // 월요일 5번(2,9,16,23,30) + 화요일 4번에서 휴무 1번 제외
        assertThat(r.lines()).noneMatch(l -> l.staffId() == 11L);
        assertThat(mine).noneMatch(l -> l.date().equals(off));
        assertThat(r.unplacedFullTime()).containsExactly("직원11");
        assertValid(c, r);
    }

    @Test
    void summaryIsOneKoreanLine() {
        Result r = new Result(List.of(new AcceptedLine(1, LocalDate.of(2027, 1, 4), 1L, 480, 720)),
                List.of(new Gap(LocalDate.of(2027, 1, 5), 3L, "마감", 1)), List.of("김직원"));
        assertThat(r.summary()).isEqualTo(
                "자동 생성: 근무 1건 배치, 인원 부족 1건(1/5 마감). 고정 근무 시간이 없어 배치하지 않은 직원: 김직원");
    }

    @Test
    void fiveAndFifteenPersonMonthsAreValidAndFast() {
        for (int n : new int[]{5, 15}) {
            List<StaffInfo> staff = new ArrayList<>();
            for (int i = 1; i <= n; i++) {
                staff.add(i % 4 == 0 ? pt(i, 10_000 + i * 50, true, days(1L, 2L, 3L))
                        : pt(i, 10_000 + i * 50, false, days(1L, 2L, 3L)));
            }
            AiContext c = ctx(staff, List.of(OPEN, MID, CLOSE), openAllDays(), demand(2, OPEN, MID, CLOSE),
                    Schedule.WeeklyHolidayPay.MINIMIZE, Schedule.Priority.FAIRNESS);

            long t0 = System.nanoTime();
            Result r = RuleScheduleGenerator.generate(c);
            long ms = (System.nanoTime() - t0) / 1_000_000;

            assertThat(ms).as(n + "명 생성 시간(ms)").isLessThan(2_000);
            assertThat(r.lines()).isNotEmpty();
            assertValid(c, r);
        }
    }
}
