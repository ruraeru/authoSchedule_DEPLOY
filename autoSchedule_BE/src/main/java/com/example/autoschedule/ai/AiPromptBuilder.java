package com.example.autoschedule.ai;

import com.example.autoschedule.ai.AiContext.*;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Weekday;
import com.example.autoschedule.service.Minutes;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

/** 1단계: 매장·구성원·정책을 AI 에 보낼 입력 JSON 으로 매핑하고, 시스템 프롬프트를 만든다. */
public final class AiPromptBuilder {

    /** 로그에 남겨 프롬프트 회귀를 추적한다. */
    public static final String PROMPT_VERSION = "schedule-v4-week";

    private AiPromptBuilder() {}

    // ---------------------------------------------------------------- 입력 JSON

    public record AiInput(Period period, StoreIn store, List<StaffIn> staff, PolicyIn policy,
                          List<Infeasible> infeasibleSlots) {}

    public record Period(String start, String end) {}

    public record StoreIn(String size, Map<String, List<String>> openingHours, List<PartIn> parts,
                          List<DemandIn> demand) {}

    public record PartIn(String id, String name, String start, String end, int breakMinutes) {}

    public record DemandIn(String day, String start, String end, int required) {}

    /** 이름·연락처는 넣지 않는다. id 로만 가리킨다(PRD 8.4 개인정보). */
    public record StaffIn(long id, String employmentType, String title, int hourlyWage, boolean minor,
                          Integer contractWeeklyHours, List<Integer> preferredWeeklyHours,
                          Map<String, List<String>> availableParts) {}

    public record PolicyIn(String weeklyHolidayPay, String priority, boolean fillContractHours) {}

    public record Infeasible(String day, String start, String end, int required, int candidates, int shortage) {}

    public static AiInput buildInput(AiContext ctx) {

        Map<String, List<String>> hours = new LinkedHashMap<>();
        for (Weekday wd : Weekday.values()) {
            DayHours h = ctx.hours().get(wd);
            if (h != null) hours.put(wd.name(), List.of(Minutes.format(h.openMin()), Minutes.format(h.closeMin())));
        }

        List<PartIn> parts = ctx.parts().values().stream()
                .sorted(Comparator.comparingInt(PartInfo::startMin))
                .map(p -> new PartIn(String.valueOf(p.id()), p.name(), Minutes.format(p.startMin()),
                        Minutes.format(p.endMin()), p.breakMinutes()))
                .toList();

        List<DemandIn> demand = ctx.demand().stream()
                .map(d -> new DemandIn(d.day().name(), Minutes.format(d.startMin()), Minutes.format(d.endMin()), d.required()))
                .toList();

        // 고정 출퇴근 시각이 있는 직원은 서버가 그대로 깐다(AiSchedulePipeline.fixedLines). AI 에는 보내지 않아 출력도 그만큼 준다
        List<StaffIn> staff = ctx.staff().values().stream().filter(AiPromptBuilder::needsAi)
                .sorted(Comparator.comparingLong(StaffInfo::id)).map(s -> {
            Map<String, List<String>> avail = new LinkedHashMap<>();
            s.partsIn(ctx.month()).forEach((wd, ids) -> {
                if (!ids.isEmpty()) avail.put(wd.name(), ids.stream().map(String::valueOf).toList());
            });
            List<Integer> pref = (s.minWeeklyHours() == null && s.maxWeeklyHours() == null) ? null
                    : List.of(s.minWeeklyHours() == null ? 0 : s.minWeeklyHours(),
                    s.maxWeeklyHours() == null ? 0 : s.maxWeeklyHours());
            return new StaffIn(s.id(), s.fullTime() ? "FULL_TIME" : "PART_TIME", s.title(), s.hourlyWage(), s.minor(),
                    s.contractWeeklyHours(), pref, avail);
        }).toList();

        return new AiInput(
                new Period(ctx.month().atDay(1).toString(), ctx.month().atEndOfMonth().toString()),
                new StoreIn(ctx.scale().name(), hours, parts, demand),
                staff,
                new PolicyIn(ctx.weeklyHolidayPay().name(), ctx.priority().name(), ctx.fillContractHours()),
                infeasibleSlots(ctx));
    }

    /** AI 가 배치할 사람: 알바생과 고정 시각이 없는 직원 */
    static boolean needsAi(StaffInfo s) {
        return !s.fullTime() || s.fixedByDay().isEmpty();
    }

    /** 사전 검증(PRD 8.1-2): 가용 인력으로 필요 인원을 채울 수 없는 요일·시간대. */
    static List<Infeasible> infeasibleSlots(AiContext ctx) {
        List<Infeasible> out = new ArrayList<>();
        for (DemandInfo d : ctx.demand()) {
            int candidates = 0;
            for (StaffInfo s : ctx.staff().values()) {
                if (canCover(ctx, s, d)) candidates++;
            }
            if (candidates < d.required()) {
                out.add(new Infeasible(d.day().name(), Minutes.format(d.startMin()), Minutes.format(d.endMin()),
                        d.required(), candidates, d.required() - candidates));
            }
        }
        return out;
    }

    private static boolean canCover(AiContext ctx, StaffInfo s, DemandInfo d) {
        if (s.fullTime()) {
            if (s.fixedByDay().isEmpty()) return true; // 시간 자유
            int[] se = s.fixedByDay().get(d.day());
            return se != null && se[0] < d.endMin() && se[1] > d.startMin();
        }
        for (Long partId : s.partsIn(ctx.month()).getOrDefault(d.day(), List.of())) {
            PartInfo p = ctx.parts().get(partId);
            if (p != null && p.startMin() < d.endMin() && p.endMin() > d.startMin()) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- 프롬프트

    public static final String SYSTEM_PROMPT = """
            당신은 소상공인 매장의 근무 패턴을 짜는 스케줄러입니다. 입력 JSON을 읽고 한 주(월~일) 근무 패턴을 JSON으로만 출력하세요.
            서버가 이 패턴을 그 달의 같은 요일마다 반복하고, 휴무 요청일은 빼고, 모자란 자리는 규칙대로 채웁니다.
            고정 출퇴근 시각이 있는 직원은 서버가 따로 배치하므로 입력 staff에 없습니다. staff에 있는 사람만 배치하세요.

            [근무 방식]
            - PART_TIME(알바생): store.parts의 파트 단위로만 배치합니다. availableParts에 있는 요일·파트에만 배치할 수 있습니다.
            - FULL_TIME(직원, 시간 자유): 요일마다 출근/퇴근 시각을 15분 단위로 정합니다. 인력이 부족한 시간대에 맞춥니다.
              fillContractHours가 true이면 직원의 contractWeeklyHours(주 소정근로시간)를 먼저 채우세요.

            [반드시 지킬 규칙 - 위반한 줄은 서버가 버립니다]
            1. 한 사람은 하루(요일)에 근무 1건만 합니다.
            2. 근무는 openingHours(영업시간) 안에서만 하며, 영업시간이 없는 요일에는 배치하지 않습니다.
            3. minor=true(연소자)는 22:00 이후까지 근무하면 안 되고, 하루 7시간(휴게 제외), 주 35시간을 넘기면 안 됩니다.
            4. 성인은 주 40시간을 넘기지 않습니다.
            5. 입력에 없는 staffId, 파트 id를 만들지 마세요.

            [최적화 방향]
            - store.demand의 요일·시간대별 required(필요 인원)를 채웁니다. infeasibleSlots는 처음부터 인원이 모자란 시간대입니다.
            - policy.weeklyHolidayPay: MINIMIZE면 알바생을 가능하면 주 15시간 미만으로, ALLOW면 희망 근무시간(preferredWeeklyHours)을 우선합니다.
            - policy.priority: FAIRNESS면 알바생 간 근무시간 차이를 줄이고, COST_SAVING이면 필요 인원만큼만 배치합니다.

            [출력]
            - rows는 근무 한 건당 문자열 한 줄이고, 공백으로 나눈 세 칸입니다. 요일은 MON TUE WED THU FRI SAT SUN.
              알바생: "요일 staffId 파트id" 예) "MON 12 5"
              직원: "요일 staffId 출근-퇴근" 예) "MON 7 09:00-18:00"
              월요일부터 일요일까지 모든 요일·파트를 빠짐없이 씁니다. 다른 글자를 붙이지 마세요.
            - notes에는 사장님께 드리는 한국어 2~3문장 요약을 쓰고, 구성원은 이름이 아니라 "#번호"로 부르세요.
              숫자 합계는 쓰지 마세요(서버가 계산합니다).
            """;

    public static String userMessage(String inputJson) {
        return "다음 입력으로 근무표를 만들어 주세요.\n" + inputJson;
    }

    public static String formatErrorMessage(String detail) {
        return "응답이 지정한 JSON 스키마와 맞지 않아 읽을 수 없습니다(" + detail + "). 스키마에 맞는 JSON만 다시 출력하세요.";
    }

    // ---------------------------------------------------------------- 출력 스키마 (Gemini responseSchema)

    public static Map<String, Object> responseSchema() {
        return obj(Map.of(
                "rows", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")),
                "notes", Map.of("type", "STRING")),
                List.of("rows", "notes"));
    }

    private static Map<String, Object> obj(Map<String, Object> props, List<String> required) {
        return Map.of("type", "OBJECT", "properties", props, "required", required);
    }

    static String priorityLabel(Schedule.Priority p) {
        return p == Schedule.Priority.COST_SAVING ? "COST_SAVING" : "FAIRNESS";
    }
}