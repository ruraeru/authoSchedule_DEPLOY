package com.example.autoschedule.service;

import com.example.autoschedule.ai.AiContext;
import com.example.autoschedule.ai.AiContext.*;
import com.example.autoschedule.ai.AiSchedulePipeline.AcceptedLine;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Weekday;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/**
 * 규칙 기반 근무표 생성(DB·외부 호출 없음). 날짜 순서대로 파트마다 필요 인원만큼 알바생을 한 명씩 고른다.
 * 직원(정규)은 요일별 고정 시간대로 먼저 배치한다.
 * 결과는 {@link ShiftValidator} 하드 제약(겹침, 연소자 22시·일 7시간·주 35시간)을 항상 통과한다.
 * 알바생은 법정 기준(일 8시간, 주 40시간)과 본인이 적은 희망 최대 주간 시간도 넘기지 않는다.
 *
 * <p>필요 인원 = 그 요일의 필요 인원(demand) 중 파트 시간대를 덮는 행의 최대값. 덮는 행이 없으면 겹치는 행의 최대값,
 * demand 가 매장에 하나도 없으면 1명. 영업시간 밖이거나 쉬는 요일의 파트는 배치도 부족 집계도 하지 않는다.
 */
public final class RuleScheduleGenerator {

    private RuleScheduleGenerator() {}

    /** 채우지 못한 칸: 그 날 그 파트에서 부족한 인원 */
    public record Gap(LocalDate date, long partId, String partName, int missing) {}

    public record Result(List<AcceptedLine> lines, List<Gap> gaps, List<String> unplacedFullTime) {

        public int unfilledCount() {
            return gaps.stream().mapToInt(Gap::missing).sum();
        }

        /** aiComment 자리에 저장하는 한 줄 요약 */
        public String summary() {
            StringBuilder sb = new StringBuilder("자동 생성: 근무 ").append(lines.size()).append("건 배치");
            if (!gaps.isEmpty()) {
                sb.append(", 인원 부족 ").append(unfilledCount()).append("건(");
                int shown = Math.min(gaps.size(), MAX_LISTED_GAPS);
                for (int i = 0; i < shown; i++) {
                    Gap g = gaps.get(i);
                    if (i > 0) sb.append(", ");
                    sb.append(g.date().getMonthValue()).append('/').append(g.date().getDayOfMonth()).append(' ')
                            .append(g.partName());
                    if (g.missing() > 1) sb.append(' ').append(g.missing()).append('명');
                }
                if (gaps.size() > shown) sb.append(" 외 ").append(gaps.size() - shown).append("곳");
                sb.append(')');
            }
            if (!unplacedFullTime.isEmpty()) {
                sb.append(". 고정 근무 시간이 없어 배치하지 않은 직원: ").append(String.join(", ", unplacedFullTime));
            }
            return sb.toString();
        }
    }

    private static final int MAX_LISTED_GAPS = 5;

    /** 사람별 누적 상태. 겹침·일·주 한도를 빠르게 확인한다. */
    private static final class Worker {
        final StaffInfo info;
        final int dailyCap;
        final int weeklyCap;
        final List<long[]> spans = new ArrayList<>();
        final Map<LocalDate, Integer> dayNet = new HashMap<>();
        final Map<LocalDate, Integer> weekNet = new HashMap<>();
        int monthNet;

        Worker(StaffInfo info, LaborRules rules) {
            this.info = info;
            int daily = Integer.MAX_VALUE;
            int weekly = Integer.MAX_VALUE;
            if (info.minor()) {
                daily = rules.minorDailyMaxMin();
                weekly = rules.minorWeeklyMaxMin();
            } else if (!info.fullTime()) { // 직원의 고정 근무는 계약대로 둔다
                daily = rules.dailyRegularMin();
                weekly = rules.weeklyRegularMin();
            }
            if (!info.fullTime() && info.maxWeeklyHours() != null) weekly = Math.min(weekly, info.maxWeeklyHours() * 60);
            this.dailyCap = daily;
            this.weeklyCap = weekly;
        }

        int week(LocalDate date) {
            return weekNet.getOrDefault(date.with(DayOfWeek.MONDAY), 0);
        }

        boolean fits(LocalDate date, int start, int end, int net, LaborRules rules) {
            if (info.daysOff().contains(date)) return false;
            if (info.minor() && end > rules.nightStartMin()) return false;
            if (dayNet.getOrDefault(date, 0) + net > dailyCap) return false;
            if (week(date) + net > weeklyCap) return false;
            long s = date.toEpochDay() * Minutes.DAY + start;
            long e = date.toEpochDay() * Minutes.DAY + end;
            for (long[] span : spans) {
                if (s < span[1] && span[0] < e) return false;
            }
            return true;
        }

        void place(LocalDate date, int start, int end, int net) {
            long base = date.toEpochDay() * Minutes.DAY;
            spans.add(new long[]{base + start, base + end});
            dayNet.merge(date, net, Integer::sum);
            weekNet.merge(date.with(DayOfWeek.MONDAY), net, Integer::sum);
            monthNet += net;
        }
    }

    public static Result generate(AiContext ctx) {
        LaborRules rules = LaborRules.forMonth(ctx.month());
        // shortcut: 달 첫 주(이전 달에 걸친 주)의 지난달 근무 시간은 모른다. 그 주 주휴 판단은 이 달 근무만으로 한다. 이전 달 근무표를 읽어 오면 풀린다.
        Map<Long, Worker> workers = new TreeMap<>();
        ctx.staff().values().forEach(s -> workers.put(s.id(), new Worker(s, rules)));
        List<PartInfo> parts = ctx.parts().values().stream()
                .sorted(Comparator.comparingInt(PartInfo::startMin).thenComparingLong(PartInfo::id)).toList();

        List<AcceptedLine> lines = new ArrayList<>();
        List<Gap> gaps = new ArrayList<>();
        List<String> unplaced = new ArrayList<>();
        for (Worker w : workers.values()) {
            if (w.info.fullTime() && w.info.fixedByDay().isEmpty()) unplaced.add(w.info.name());
        }

        YearMonth month = ctx.month();
        for (int d = 1; d <= month.lengthOfMonth(); d++) {
            LocalDate date = month.atDay(d);
            Weekday wd = Weekday.of(date.getDayOfWeek());
            DayHours open = ctx.hours().get(wd);
            boolean hoursKnown = !ctx.hours().isEmpty();
            if (hoursKnown && open == null) continue; // 쉬는 날

            for (Worker w : workers.values()) {
                int[] fixed = w.info.fullTime() ? w.info.fixedByDay().get(wd) : null;
                if (fixed == null || fixed[1] - fixed[0] >= Minutes.DAY) continue;
                if (hoursKnown && (fixed[0] < open.openMin() || fixed[1] > open.closeMin())) continue;
                int net = fixed[1] - fixed[0] - BreakCalculator.resolve(fixed[1] - fixed[0], 0, null);
                if (!w.fits(date, fixed[0], fixed[1], net, rules)) continue;
                w.place(date, fixed[0], fixed[1], net);
                lines.add(new AcceptedLine(w.info.id(), date, null, fixed[0], fixed[1]));
            }

            for (PartInfo part : parts) {
                if (hoursKnown && (part.startMin() < open.openMin() || part.endMin() > open.closeMin())) continue;
                int required = requiredFor(ctx, wd, part);
                int span = part.endMin() - part.startMin();
                int net = span - BreakCalculator.resolve(span, 0, part.breakMinutes());
                int placed = 0;
                while (placed < required) {
                    Worker pick = pick(ctx, workers.values(), wd, date, part, net, rules);
                    if (pick == null) break;
                    pick.place(date, part.startMin(), part.endMin(), net);
                    lines.add(new AcceptedLine(pick.info.id(), date, part.id(), part.startMin(), part.endMin()));
                    placed++;
                }
                if (placed < required) gaps.add(new Gap(date, part.id(), part.name(), required - placed));
            }
        }
        lines.sort(Comparator.comparing(AcceptedLine::date).thenComparingInt(AcceptedLine::startMin)
                .thenComparingLong(AcceptedLine::staffId));
        return new Result(List.copyOf(lines), List.copyOf(gaps), List.copyOf(unplaced));
    }

    private static Worker pick(AiContext ctx, Collection<Worker> workers, Weekday wd, LocalDate date, PartInfo part,
                               int net, LaborRules rules) {
        boolean minimize = ctx.weeklyHolidayPay() == Schedule.WeeklyHolidayPay.MINIMIZE;
        boolean cost = ctx.priority() == Schedule.Priority.COST_SAVING;
        Worker best = null;
        int bestBand = 0;
        for (Worker w : workers) {
            if (w.info.fullTime()) continue;
            if (!w.info.partsByDay().getOrDefault(wd, List.of()).contains(part.id())) continue;
            if (!w.fits(date, part.startMin(), part.endMin(), net, rules)) continue;
            int band = minimize ? band(w.week(date), net, rules) : 0;
            if (best == null || better(w, band, best, bestBand, cost)) {
                best = w;
                bestBand = band;
            }
        }
        return best;
    }

    /** 0: 이번 주 15시간 미만으로 남는다, 1: 이미 15시간 이상이다, 2: 이 근무로 새로 15시간을 넘는다. */
    private static int band(int weekNow, int net, LaborRules rules) {
        int line = rules.weeklyHolidayMinMinutes();
        if (weekNow + net < line) return 0;
        return weekNow >= line ? 1 : 2;
    }

    private static boolean better(Worker a, int bandA, Worker b, int bandB, boolean cost) {
        if (bandA != bandB) return bandA < bandB;
        if (cost && a.info.hourlyWage() != b.info.hourlyWage()) return a.info.hourlyWage() < b.info.hourlyWage();
        if (a.monthNet != b.monthNet) return a.monthNet < b.monthNet;
        return a.info.id() < b.info.id();
    }

    private static int requiredFor(AiContext ctx, Weekday wd, PartInfo part) {
        if (ctx.demand().isEmpty()) return 1;
        int covering = 0;
        int overlapping = 0;
        for (DemandInfo d : ctx.demand()) {
            if (d.day() != wd) continue;
            if (d.startMin() <= part.startMin() && d.endMin() >= part.endMin()) covering = Math.max(covering, d.required());
            else if (d.startMin() < part.endMin() && part.startMin() < d.endMin()) overlapping = Math.max(overlapping, d.required());
        }
        return covering > 0 ? covering : overlapping;
    }
}
