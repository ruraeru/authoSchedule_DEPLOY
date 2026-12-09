package com.example.autoschedule.dto;

import com.example.autoschedule.entity.Part;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Shift;
import com.example.autoschedule.entity.Worker;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.example.autoschedule.exception.ApiException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** api-spec 6장 Schedule. 연차(leaves)는 DB 에서 status=ANNUAL_LEAVE 인 shifts 행으로 저장된다. */
public class ScheduleDto {

    public static final String ENGINE_RULE = "RULE";
    public static final String ENGINE_AI = "AI";

    /** api-spec 의 priority 는 FAIRNESS | COST, DB 는 COST_SAVING. */
    public static Schedule.Priority toPriority(String value) {
        if (value == null) return Schedule.Priority.FAIRNESS;
        return switch (value) {
            case "COST", "COST_SAVING" -> Schedule.Priority.COST_SAVING;
            case "FAIRNESS" -> Schedule.Priority.FAIRNESS;
            default -> throw ApiException.badRequest("우선순위 값이 올바르지 않습니다. (FAIRNESS | COST)");
        };
    }

    public static String fromPriority(Schedule.Priority p) {
        return p == Schedule.Priority.COST_SAVING ? "COST" : "FAIRNESS";
    }

    // ---------- 공통 조각 ----------

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class ShiftBody {
        /** 클라이언트가 만든 UUID. 서버는 그대로 저장/반환한다. */
        @Size(max = 36)
        private String id;
        private Long staffId;
        @Size(max = 10)
        private String date;
        @Size(max = 5)
        private String start;
        @Size(max = 5)
        private String end;
        @Size(max = 20)
        private String partId;
        @Size(max = 5)
        private String breakStart;
        @Min(0)
        @Max(1440)
        private int breakMinutes;
        private boolean tentative;

        public Shift toEntity(Schedule schedule, Worker worker, Part part) {
            Shift s = new Shift();
            s.setId(id);
            s.setSchedule(schedule);
            s.setWorker(worker);
            s.setPart(part);
            s.setWorkDate(LocalDate.parse(date));
            s.setStartTime(TimeText.parse(start));
            s.setEndTime(TimeText.parse(end));
            s.setBreakMinutes(breakMinutes);
            s.setBreakStartTime(TimeText.parse(breakStart));
            s.setStatus(tentative ? Shift.Status.TENTATIVE : Shift.Status.NORMAL);
            return s;
        }

        public static ShiftBody from(Shift s) {
            return ShiftBody.builder()
                    .id(s.getId())
                    .staffId(s.getWorker().getId())
                    .date(s.getWorkDate().toString())
                    .start(TimeText.format(s.getStartTime()))
                    .end(TimeText.formatEnd(s.getStartTime(), s.getEndTime()))
                    .partId(s.getPart() == null ? null : String.valueOf(s.getPart().getId()))
                    .breakStart(TimeText.format(s.getBreakStartTime()))
                    .breakMinutes(s.getBreakMinutes() == null ? 0 : s.getBreakMinutes())
                    .tentative(s.getStatus() == Shift.Status.TENTATIVE)
                    .build();
        }
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class LeaveBody {
        @Size(max = 36)
        private String id;
        private Long staffId;
        @Size(max = 10)
        private String date;
        @Size(max = 20)
        private String type;

        /** 연차는 시간 없이 ANNUAL_LEAVE 상태로 저장한다(유급 8h 계산은 서비스에서). */
        public Shift toEntity(Schedule schedule, Worker worker) {
            Shift s = new Shift();
            s.setId(id);
            s.setSchedule(schedule);
            s.setWorker(worker);
            s.setWorkDate(LocalDate.parse(date));
            s.setBreakMinutes(0);
            s.setStatus(Shift.Status.ANNUAL_LEAVE);
            return s;
        }

        public static LeaveBody from(Shift s) {
            return LeaveBody.builder()
                    .id(s.getId())
                    .staffId(s.getWorker().getId())
                    .date(s.getWorkDate().toString())
                    .type("ANNUAL")
                    .build();
        }
    }

    @Getter
    @AllArgsConstructor
    public static class Policy {
        private Schedule.WeeklyHolidayPay weeklyHolidayPay;
        private String priority;
    }

    // ---------- 요청 ----------

    /** POST /schedules (직접 만들기) */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class CreateRequest {
        @NotNull
        private LocalDate periodStart;
        private boolean prefillFixed;
    }

    /** POST /schedules/generate (AI) */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class GenerateRequest {
        @NotNull
        private LocalDate periodStart;
        private Schedule.WeeklyHolidayPay weeklyHolidayPay = Schedule.WeeklyHolidayPay.MINIMIZE;
        @Size(max = 20)
        private String priority = "FAIRNESS";
        private boolean fillContractHours;
        /** RULE(기본, 서버 규칙 생성) | AI(LLM) */
        @Size(max = 10)
        private String engine = ENGINE_RULE;

        public Schedule.Priority priorityEnum() {
            return toPriority(priority);
        }

        /** 비어 있으면 RULE. 모르는 값은 400. */
        public String engineValue() {
            if (engine == null || engine.isBlank()) return ENGINE_RULE;
            if (ENGINE_RULE.equals(engine) || ENGINE_AI.equals(engine)) return engine;
            throw ApiException.badRequest("생성 방식 값이 올바르지 않습니다. (RULE | AI)");
        }
    }

    /** PUT /schedules/{id}/shifts - 통째 교체 */
    @Getter
    @Setter
    @NoArgsConstructor
    public static class SaveShiftsRequest {
        @Size(max = 2000)
        private List<@Valid ShiftBody> shifts = new ArrayList<>();
        @Size(max = 2000)
        private List<@Valid LeaveBody> leaves = new ArrayList<>();
        /** 마지막으로 받은 근무표의 version. 없으면(옛 클라이언트) 충돌 검사를 건너뛴다. */
        private Long version;
    }

    // ---------- 응답 ----------

    /** 서버가 계산한 합계. GET /schedules/{id}/report 의 summary 와 같은 계산(같은 주 귀속 규칙)이라 값이 같다. */
    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Totals {
        private double totalWorkHours;
        private long basePay;
        private long weeklyHolidayPay;
        private long overtimePremium;
        private long nightPremium;
        private long totalLaborCost;
        private int holidayPayTargetCount;
    }

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Response {
        private Long id;
        private String periodStart;
        private String periodEnd;
        private Schedule.Status status;
        private Schedule.GenerationType source;
        private Policy policy;
        private List<ShiftBody> shifts;
        private List<LeaveBody> leaves;
        private String aiComment;
        private String updatedAt;
        /** 낙관적 락 version: PUT /schedules/{id}/shifts 에 그대로 돌려보낸다. */
        private long version;
        /** "RULE" | "AI". 예전 근무표는 null */
        private String engine;
        /** 서버 계산 합계. 서비스를 거치지 않고 만든 응답(테스트)에서는 null */
        private Totals totals;
        /** 확정된 근무표를 고쳐 저장한 응답에서만: 이번 저장으로 근무가 바뀐 사람 수 */
        @Setter
        private int changedWorkers;

        public static Response from(Schedule s) {
            return from(s, null);
        }

        public static Response from(Schedule s, Totals totals) {
            YearMonth ym = YearMonth.parse(s.getTargetYearMonth());
            List<Shift> sorted = s.getShifts().stream()
                    .sorted(Comparator.comparing(Shift::getWorkDate)
                            .thenComparing(Shift::getStartTime, Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();
            return Response.builder()
                    .id(s.getId())
                    .periodStart(ym.atDay(1).toString())
                    .periodEnd(ym.atEndOfMonth().toString())
                    .status(s.getStatus())
                    .source(s.getGenerationType())
                    .policy(new Policy(
                            s.getWeeklyHolidayPay() == null ? Schedule.WeeklyHolidayPay.ALLOW : s.getWeeklyHolidayPay(),
                            fromPriority(s.getPriority())))
                    .shifts(sorted.stream()
                            .filter(x -> x.getStatus() == Shift.Status.NORMAL || x.getStatus() == Shift.Status.TENTATIVE)
                            .map(ShiftBody::from).toList())
                    .leaves(sorted.stream()
                            .filter(x -> x.getStatus() == Shift.Status.ANNUAL_LEAVE)
                            .map(LeaveBody::from).toList())
                    .aiComment(s.getAiComment() == null ? "" : s.getAiComment())
                    .updatedAt(s.getUpdatedAt() == null ? null : s.getUpdatedAt().toString())
                    .version(s.getVersion())
                    .engine(s.getEngine())
                    .totals(totals)
                    .build();
        }
    }
}