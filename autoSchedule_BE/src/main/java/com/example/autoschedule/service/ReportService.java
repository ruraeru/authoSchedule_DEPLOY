package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.dto.ScheduleReportDto;
import com.example.autoschedule.dto.ScheduleReportDto.*;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Shift;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Worker;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.ScheduleRepository;
import com.example.autoschedule.repository.WorkerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 대시보드 리포트: 주휴수당 대상자 수와 예상 인건비를 서버에서 계산한다(PRD F4: LLM 이 아니라 서버가 수치를 계산).
 * 달에 걸친 주(예: 11/30(월)~12/6(일))는 이웃 달 근무표의 근무도 가져와 주 단위로 정확히 판정한다.
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    private final CurrentStore currentStore;
    private final ScheduleRepository scheduleRepository;
    private final WorkerRepository workerRepository;

    @Transactional(readOnly = true)
    public ScheduleReportDto.Response report(Long userId, Long scheduleId) {
        Store store = currentStore.find(userId)
                .orElseThrow(() -> ApiException.notFound("매장 정보를 찾을 수 없습니다."));
        Schedule schedule = scheduleRepository.findByIdAndStoreId(scheduleId, store.getId())
                .orElseThrow(() -> ApiException.notFound("근무표를 찾을 수 없습니다."));
        return report(store, schedule);
    }

    /** 매장·근무표를 이미 찾은 곳(사장님 리포트, 알바생 급여 명세서)이 함께 쓰는 리포트 계산 */
    @Transactional(readOnly = true)
    public ScheduleReportDto.Response report(Store store, Schedule schedule) {
        List<Worker> workers = workerRepository.findByStoreIdOrderById(store.getId());
        Computed c = compute(store, schedule, workers, repoNeighbors(store));
        LaborCostCalculator.Result r = c.result();

        Map<Long, Worker> byId = new HashMap<>();
        workers.forEach(w -> byId.put(w.getId(), w));
        List<WorkerRow> rows = new ArrayList<>();
        List<Target> targets = new ArrayList<>();
        List<Person> deductionUnset = new ArrayList<>();
        long totalDeductions = 0;
        boolean insured = false;
        for (LaborCostCalculator.WorkerResult wr : r.workers()) {
            if (wr.workMinutes() == 0 && wr.leaveMinutes() == 0 && wr.weeks().isEmpty()) continue; // 이번 달 배치 없음
            Worker w = byId.get(wr.worker().id());
            Deductions d = DeductionCalculator.calculate(w.getDeductionType(), wr.total(), c.month());
            totalDeductions += d.getTotal();
            if (w.getDeductionType() == Worker.DeductionType.NONE) {
                deductionUnset.add(Person.builder().workerId(w.getId()).name(w.getName()).build());
            }
            insured |= w.getDeductionType() == Worker.DeductionType.INSURANCE_4;
            rows.add(WorkerRow.builder()
                    .workerId(w.getId()).name(w.getName()).employmentType(w.getEmploymentType())
                    .hourlyWage(wr.worker().hourlyWage()).workDays(wr.workDays())
                    .workHours(hours(wr.workMinutes())).leaveHours(hours(wr.leaveMinutes()))
                    .overtimeHours(hours(wr.overtimeMinutes())).nightHours(hours(wr.nightMinutes()))
                    .basePay(wr.basePay()).weeklyHolidayPay(wr.weeklyHolidayPay())
                    .overtimePremium(wr.overtimePremium()).nightPremium(wr.nightPremium()).totalPay(wr.total())
                    .deductionType(w.getDeductionType()).deductions(d).netPay(wr.total() - d.getTotal())
                    .weeks(wr.weeks().stream().map(l -> WeekRow.builder()
                            .weekStart(l.weekStart().toString()).workHours(hours(l.workMinutes()))
                            .holidayPayEligible(l.eligible()).countedInThisMonth(l.countedInMonth()).build()).toList())
                    .build());
            if (!w.isFullTime() && wr.qualifyingWeeks() > 0) {
                targets.add(Target.builder().workerId(w.getId()).name(w.getName())
                        .qualifyingWeeks(wr.qualifyingWeeks()).build());
            }
        }

        int minimumWage = LaborRules.forMonth(c.month()).minimumWage();
        List<BelowMinimum> below = workers.stream().filter(w -> w.getHourlyWage() < minimumWage)
                .map(w -> BelowMinimum.builder().workerId(w.getId()).name(w.getName()).hourlyWage(w.getHourlyWage()).build())
                .toList();

        List<String> warnings = new ArrayList<>(c.warnings());
        if (insured) {
            warnings.add("4대보험은 " + LaborRules.insuranceRates(c.month().getYear()).year()
                    + "년 근로자 부담 요율로 계산했고 근로소득세(간이세액)는 빠져 있습니다.");
        }

        return ScheduleReportDto.Response.builder()
                .scheduleId(schedule.getId())
                .month(schedule.getTargetYearMonth())
                .status(schedule.getStatus())
                .premiumApplied(c.premiums())
                .summary(Summary.builder()
                        .totalWorkHours(hours(r.workMinutes()))
                        .basePay(r.basePay()).weeklyHolidayPay(r.weeklyHolidayPay())
                        .overtimePremium(r.overtimePremium()).nightPremium(r.nightPremium())
                        .totalLaborCost(r.total())
                        .holidayPayTargetCount(r.holidayPayTargetCount()).holidayPayTargets(targets)
                        .totalDeductions(totalDeductions).totalNetPay(r.total() - totalDeductions).build())
                .workers(rows)
                .warnings(warnings)
                .minimumWage(minimumWage)
                .belowMinimumWage(below)
                .deductionUnset(deductionUnset)
                .build();
    }

    // ---------------------------------------------------------------- 화면 응답용 합계 (리포트와 같은 계산)

    /** 근무표 응답 + 서버 계산 합계. 근무표를 돌려주는 모든 경로가 이것을 쓴다. */
    public ScheduleDto.Response toResponse(Store store, Schedule schedule) {
        return ScheduleDto.Response.from(schedule, totals(compute(store, schedule,
                workerRepository.findByStoreIdOrderById(store.getId()), repoNeighbors(store))));
    }

    /** 목록 응답. 이웃 달은 이미 읽은 목록에서 찾아 쿼리를 늘리지 않는다. */
    public List<ScheduleDto.Response> toResponses(Store store, List<Schedule> schedules) {
        List<Worker> workers = workerRepository.findByStoreIdOrderById(store.getId());
        Function<YearMonth, List<Schedule>> neighbors = m -> schedules.stream()
                .filter(x -> x.getTargetYearMonth().equals(m.toString())).toList();
        return schedules.stream()
                .map(x -> ScheduleDto.Response.from(x, totals(compute(store, x, workers, neighbors)))).toList();
    }

    /** 저장 컬럼(total_work_hours, expected_labor_cost, holiday_pay_target_count)을 리포트와 같은 계산으로 다시 채운다. */
    public void refresh(Store store, Schedule schedule) {
        applyStored(schedule, compute(store, schedule, workerRepository.findByStoreIdOrderById(store.getId()),
                repoNeighbors(store)).result());
    }

    /** 구성원·규모가 바뀐 뒤 매장의 모든 근무표 저장 컬럼을 다시 채운다. */
    public void refreshAll(Store store, List<Schedule> schedules) {
        List<Worker> workers = workerRepository.findByStoreIdOrderById(store.getId());
        Function<YearMonth, List<Schedule>> neighbors = m -> schedules.stream()
                .filter(x -> x.getTargetYearMonth().equals(m.toString())).toList();
        for (Schedule s : schedules) applyStored(s, compute(store, s, workers, neighbors).result());
    }

    private static void applyStored(Schedule schedule, LaborCostCalculator.Result r) {
        schedule.setTotalWorkHours((int) Math.round(r.workMinutes() / 60.0));
        schedule.setExpectedLaborCost((int) r.total());
        schedule.setHolidayPayTargetCount(r.holidayPayTargetCount());
    }

    private static ScheduleDto.Totals totals(Computed c) {
        LaborCostCalculator.Result r = c.result();
        return ScheduleDto.Totals.builder().totalWorkHours(hours(r.workMinutes()))
                .basePay(r.basePay()).weeklyHolidayPay(r.weeklyHolidayPay())
                .overtimePremium(r.overtimePremium()).nightPremium(r.nightPremium()).totalLaborCost(r.total())
                .holidayPayTargetCount(r.holidayPayTargetCount()).build();
    }

    // ---------------------------------------------------------------- 계산 한 곳

    private record Computed(YearMonth month, boolean premiums, LaborCostCalculator.Result result,
                            List<String> warnings) {}

    /**
     * 리포트·응답 합계·저장 컬럼이 모두 쓰는 유일한 계산 경로. 주는 월~일이고 월요일이 속한 달에 귀속된다
     * (LaborCostCalculator). 달에 걸친 주는 이웃 달 근무를 함께 넣어 판정한다.
     */
    private Computed compute(Store store, Schedule schedule, List<Worker> workers,
                             Function<YearMonth, List<Schedule>> neighbors) {
        YearMonth month = YearMonth.parse(schedule.getTargetYearMonth());
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        LocalDate rangeStart = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate rangeEnd = last.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));

        List<Shift> shifts = new ArrayList<>(schedule.getShifts());
        List<String> warnings = new ArrayList<>();
        if (rangeStart.isBefore(first)) {
            addNeighbor(neighbors.apply(month.minusMonths(1)), d -> !d.isBefore(rangeStart), shifts, warnings, "이전 달");
        }
        if (rangeEnd.isAfter(last)) {
            addNeighbor(neighbors.apply(month.plusMonths(1)), d -> !d.isAfter(rangeEnd), shifts, warnings, "다음 달");
        }

        List<LaborCostCalculator.WorkerInfo> infos = workers.stream()
                .map(w -> new LaborCostCalculator.WorkerInfo(w.getId(), w.getName(), w.isFullTime(), w.getHourlyWage()))
                .toList();
        boolean premiums = store.getScale() == Store.Scale.OVER_5;
        return new Computed(month, premiums,
                LaborCostCalculator.calculate(month, premiums, infos, LaborCostCalculator.payBlocks(shifts)), warnings);
    }

    private Function<YearMonth, List<Schedule>> repoNeighbors(Store store) {
        return m -> scheduleRepository.findByStoreIdAndTargetYearMonth(store.getId(), m.toString());
    }

    /** 이웃 달은 확정본이 있으면 그것, 없으면 가장 최근 작성 중 근무표의 근무를 쓴다. */
    private static void addNeighbor(List<Schedule> candidates, Predicate<LocalDate> inRange,
                                    List<Shift> into, List<String> warnings, String label) {
        Optional<Schedule> chosen = candidates.stream().filter(s -> s.getStatus() == Schedule.Status.CONFIRMED)
                .max(Comparator.comparing(Schedule::getId));
        if (chosen.isEmpty()) chosen = candidates.stream().max(Comparator.comparing(Schedule::getId));
        if (chosen.isEmpty()) {
            warnings.add(label + " 근무표가 없어 달에 걸친 주는 이 달 근무만으로 계산했습니다.");
            return;
        }
        chosen.get().getShifts().stream().filter(s -> inRange.test(s.getWorkDate())).forEach(into::add);
    }

    static double hours(int minutes) {
        return Math.round(minutes / 60.0 * 100) / 100.0;
    }
}