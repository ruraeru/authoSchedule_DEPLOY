package com.example.autoschedule.ai;

import com.example.autoschedule.ai.AiContext.*;
import com.example.autoschedule.ai.ScheduleAiClient.Turn;
import com.example.autoschedule.entity.Shift;
import com.example.autoschedule.entity.Weekday;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.service.BreakCalculator;
import com.example.autoschedule.service.Minutes;
import com.example.autoschedule.service.RuleScheduleGenerator;
import com.example.autoschedule.service.ShiftValidator;
import com.example.autoschedule.service.WorkBlock;
import com.example.autoschedule.dto.TimeText;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.function.LongSupplier;

/**
 * AI 호출 → 파싱 → 규칙 검증 → 규칙 생성기로 보충. DB 를 모르는 순수 파이프라인이다.
 * AI 는 한 주(월~일) 패턴만 짠다(약 30줄). 한 달 치(120줄 이상)를 쓰게 하면 9b 모델은 몇 분이 걸리고 중간에 멈췄다.
 * 호출은 한 번이다(JSON 이 깨졌을 때만 한 번 더). 규칙을 어긴 줄은 다시 쓰게 하지 않고 버린다: 전체를 다시 받는 보정은
 * 시간이 두 배로 들고 앞선 답까지 문맥에 실려 문맥 창(OllamaClient.NUM_CTX)을 넘기기 쉬웠다.
 * 버린 자리·휴무 요청일·고정 출퇴근 직원은 RuleScheduleGenerator.generate(ctx, seed) 가 같은 규칙으로 채운다.
 */
@Slf4j
@Component
public class AiSchedulePipeline {

    /** 남은 예산이 이보다 적으면 보정·형식 재요청 호출을 시작하지 않는다. */
    static final long MIN_REMAINING_MILLIS = 90_000; // 재요청의 타임아웃은 남은 예산이다. 90초보다 짧은 타임아웃으로는 부르지 않는다

    public record AcceptedLine(long staffId, LocalDate date, Long partId, int startMin, int endMin) {}

    /** aiLines: 최종 근무 중 AI 가 짠 줄 수(나머지는 규칙 생성기가 채웠다) */
    public record Result(List<AcceptedLine> lines, String notes, int unfilledCount, int removedCount, int aiLines,
                         int calls) {}

    private record Checked(List<AcceptedLine> lines, List<String> violations) {}

    private final ScheduleAiClient client;
    private final JsonMapper mapper;
    private final long budgetMillis;
    private final LongSupplier clock;

    @Autowired
    public AiSchedulePipeline(ScheduleAiClient client, JsonMapper mapper,
                              @Value("${gemini.total-budget-seconds:180}") long budgetSeconds) {
        this(client, mapper, budgetSeconds * 1000, System::currentTimeMillis);
    }

    AiSchedulePipeline(ScheduleAiClient client, JsonMapper mapper, long budgetMillis, LongSupplier clock) {
        this.client = client;
        this.mapper = mapper;
        this.budgetMillis = budgetMillis;
        this.clock = clock;
    }

    public Result run(AiContext ctx) {
        long t0 = clock.getAsLong();
        String inputJson = mapper.writeValueAsString(AiPromptBuilder.buildInput(ctx));
        Parsed parsed = callAndParse(List.of(Turn.user(AiPromptBuilder.userMessage(inputJson))), t0);

        // 1) 주간 패턴 줄을 그 달의 같은 요일마다 펼친다(휴무 요청일은 뺀다)
        List<String> violations = new ArrayList<>();
        List<AiOutput.AiShift> shifts = new ArrayList<>();
        for (String row : parsed.output.rows()) {
            List<AiOutput.AiShift> expanded = expand(ctx, row);
            if (expanded == null) violations.add("형식이 올바르지 않은 줄입니다: " + row);
            else shifts.addAll(expanded);
        }
        // 2) 줄마다 검사하고, 법정 한도 등 여러 줄이 얽힌 위반은 뒤의 줄부터 버린다
        Checked checked = check(ctx, shifts);
        violations.addAll(checked.violations);
        violations.forEach(v -> log.warn("AI line rejected: storeId={} month={} reason={}", ctx.storeId(), ctx.month(), v));
        List<AcceptedLine> ai = new ArrayList<>(checked.lines);
        int removed = violations.size() + dropUntilValid(ctx, ai);

        // 3) AI 근무를 깔고 고정 직원과 남은 필요 인원은 규칙 생성기가 채운다
        RuleScheduleGenerator.Result filled = RuleScheduleGenerator.generate(ctx, ai);
        List<AcceptedLine> lines = new ArrayList<>(filled.lines());
        removed += dropUntilValid(ctx, lines);
        List<ShiftValidator.Violation> left = collectViolations(ctx, lines);
        if (!left.isEmpty()) { // 위 루프가 풀지 못한 위반(blockIds 없음 등)은 하드 제약을 어긴 채 저장하지 않는다
            left.forEach(v -> log.warn("AI schedule violation remains: storeId={} month={} reason={}",
                    ctx.storeId(), ctx.month(), v.message()));
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "AI가 조건에 맞는 근무를 만들지 못했습니다. 조건을 확인하고 다시 시도하세요.");
        }
        log.info("AI schedule: promptVersion={} calls={} rows={} aiLines={} total={} removed={} unfilled={} ms={}",
                AiPromptBuilder.PROMPT_VERSION, parsed.calls, parsed.output.rows().size(), ai.size(), lines.size(), removed,
                filled.unfilledCount(), clock.getAsLong() - t0);
        return new Result(lines, parsed.output.notes(), filled.unfilledCount(), removed, ai.size(), parsed.calls);
    }

    /** "요일 staffId 파트id" / "요일 staffId HH:MM-HH:MM" 한 줄을 그 달의 같은 요일 날짜마다 펼친다. 읽지 못하면 null */
    static List<AiOutput.AiShift> expand(AiContext ctx, String row) {
        String[] f = row == null ? new String[0] : row.trim().split("\\s+");
        if (f.length != 3) return null;
        Weekday wd;
        long staffId;
        try {
            wd = Weekday.valueOf(f[0].toUpperCase(Locale.ROOT));
            staffId = Long.parseLong(f[1].replace("#", ""));
        } catch (IllegalArgumentException e) { // NumberFormatException 포함
            return null;
        }
        StaffInfo st = ctx.staff().get(staffId);
        int dash = f[2].indexOf('-');
        List<AiOutput.AiShift> out = new ArrayList<>();
        for (LocalDate d = ctx.month().atDay(1); !d.isAfter(ctx.month().atEndOfMonth()); d = d.plusDays(1)) {
            if (Weekday.of(d.getDayOfWeek()) != wd || (st != null && st.daysOff().contains(d))) continue;
            out.add(dash > 0
                    ? new AiOutput.AiShift(staffId, d.toString(), f[2].substring(0, dash), f[2].substring(dash + 1), null)
                    : new AiOutput.AiShift(staffId, d.toString(), null, null, f[2]));
        }
        return out;
    }

    // ---------------------------------------------------------------- 호출 + 파싱 (형식 오류는 1회 재요청)

    private record Parsed(AiOutput output, String raw, int calls) {}

    private Parsed callAndParse(List<Turn> turns, long t0) {
        // 첫 호출은 클라이언트 기본 제한을 그대로 쓴다(예산보다 길 수 있다). 이후 호출은 남은 예산을 넘지 못한다.
        String raw = turns.size() == 1
                ? client.generate(AiPromptBuilder.SYSTEM_PROMPT, turns, AiPromptBuilder.responseSchema())
                : client.generate(AiPromptBuilder.SYSTEM_PROMPT, turns, AiPromptBuilder.responseSchema(), remaining(t0));
        AiOutput out = tryParse(raw);
        if (out != null) return new Parsed(out, raw, 1);
        if (!canStartCall(t0)) throw new ApiException(HttpStatus.BAD_GATEWAY, "AI 응답을 해석하지 못했습니다. 다시 시도하세요.");

        List<Turn> retry = new ArrayList<>(turns);
        retry.add(Turn.model(raw));
        retry.add(Turn.user(AiPromptBuilder.formatErrorMessage("JSON 파싱 실패")));
        String raw2 = client.generate(AiPromptBuilder.SYSTEM_PROMPT, retry, AiPromptBuilder.responseSchema(), remaining(t0));
        AiOutput out2 = tryParse(raw2);
        if (out2 == null) throw new ApiException(HttpStatus.BAD_GATEWAY, "AI 응답을 해석하지 못했습니다. 다시 시도하세요.");
        return new Parsed(out2, raw2, 2);
    }

    private java.time.Duration remaining(long t0) {
        return java.time.Duration.ofMillis(budgetMillis - (clock.getAsLong() - t0));
    }

    /** 남은 예산이 MIN_REMAINING_MILLIS 보다 적으면 새 호출을 시작하지 않는다(시작하면 클라이언트 제한까지 붙잡힌다). */
    private boolean canStartCall(long t0) {
        return budgetMillis - (clock.getAsLong() - t0) >= MIN_REMAINING_MILLIS;
    }

    private AiOutput tryParse(String raw) {
        try {
            String json = raw.trim();
            if (json.startsWith("```")) {
                json = json.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
            }
            AiOutput out = mapper.readValue(json, AiOutput.class);
            if (out == null || out.rows() == null) return null;
            return out;
        } catch (RuntimeException e) {
            String clipped = raw.length() > 200 ? raw.substring(0, 200) : raw;
            log.warn("AI response parse failed: rawLength={} snippet={} error={}", raw.length(),
                    clipped.replaceAll("\\s+", " "), e.getMessage());
            return null;
        }
    }

    // ---------------------------------------------------------------- 줄 단위 검사 (api-spec toShifts + R-01)

    private Checked check(AiContext ctx, List<AiOutput.AiShift> shifts) {
        List<AcceptedLine> lines = new ArrayList<>();
        List<String> violations = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (AiOutput.AiShift s : shifts) {
            String tag = "#" + s.staffId() + " " + s.date();
            StaffInfo st = s.staffId() == null ? null : ctx.staff().get(s.staffId());
            if (st == null) {
                violations.add("존재하지 않는 staffId입니다: " + tag);
                continue;
            }
            LocalDate date;
            try {
                date = LocalDate.parse(s.date());
            } catch (RuntimeException e) {
                violations.add(tag + ": 날짜 형식이 올바르지 않습니다.");
                continue;
            }
            if (!ctx.month().equals(java.time.YearMonth.from(date))) {
                violations.add(tag + ": 생성 기간(" + ctx.month() + ") 밖의 날짜입니다.");
                continue;
            }
            if (st.daysOff().contains(date)) {
                violations.add(tag + ": 휴무 요청일입니다.");
                continue;
            }
            Weekday wd = Weekday.of(date.getDayOfWeek());

            int start;
            int end;
            Long partId = null;
            if (st.fullTime()) {
                if (!st.fixedByDay().isEmpty()) {
                    violations.add(tag + ": 고정 출퇴근 시각이 있는 직원은 서버가 배치합니다.");
                    continue;
                }
                try {
                    LocalTime a = TimeText.parse(s.start());
                    LocalTime b = TimeText.parse(s.end());
                    start = snap15(Minutes.ofStart(a));
                    end = snap15(Minutes.ofEnd(a, b));
                } catch (RuntimeException e) {
                    violations.add(tag + ": 출퇴근 시각 형식이 올바르지 않습니다. (HH:MM)");
                    continue;
                }
                if (start % 15 != 0 || end % 15 != 0) {
                    violations.add(tag + ": 직원 출퇴근 시각은 15분 단위여야 합니다.");
                    continue;
                }
            } else {
                PartInfo part = null;
                try {
                    if (s.partId() != null && !s.partId().isBlank()) part = ctx.parts().get(Long.valueOf(s.partId()));
                } catch (NumberFormatException ignored) {
                    // part stays null
                }
                if (part == null) {
                    violations.add(tag + ": 알바생은 유효한 partId로 배치해야 합니다.");
                    continue;
                }
                if (!st.partsOn(date).contains(part.id())) {
                    violations.add(tag + ": 알바생이 근무할 수 없는 요일/파트입니다. (" + part.name() + ")");
                    continue;
                }
                partId = part.id();
                start = part.startMin();
                end = part.endMin();
            }
            if (end <= start || end - start >= Minutes.DAY) {
                violations.add(tag + ": 퇴근 시각이 출근 시각보다 늦어야 합니다.");
                continue;
            }
            if (!ctx.hours().isEmpty()) {
                DayHours h = ctx.hours().get(wd);
                if (h == null || start < h.openMin() || end > h.closeMin()) {
                    violations.add(tag + ": 영업시간 밖입니다. (" + Minutes.format(start) + "~" + Minutes.format(end) + ")");
                    continue;
                }
            }
            if (!seen.add(st.id() + "|" + date)) {
                violations.add(tag + ": 한 사람은 하루에 근무 1건만 가능합니다.");
                continue;
            }
            lines.add(new AcceptedLine(st.id(), date, partId, start, end));
        }
        return new Checked(lines, violations);
    }

    private static int snap15(int minutes) {
        return (int) Math.round(minutes / 15.0) * 15;
    }

    // ---------------------------------------------------------------- 규칙 엔진 연결

    /** 이름은 프롬프트에 노출하지 않으므로 "#id" 로 부른다. 휴게는 저장 시와 같은 공식으로 계산한다. */
    private static List<WorkBlock> toBlocks(AiContext ctx, List<AcceptedLine> lines) {
        List<WorkBlock> blocks = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            AcceptedLine l = lines.get(i);
            StaffInfo st = ctx.staff().get(l.staffId());
            PartInfo part = l.partId() == null ? null : ctx.parts().get(l.partId());
            int brk = BreakCalculator.resolve(l.endMin() - l.startMin(), 0, part == null ? null : part.breakMinutes());
            blocks.add(new WorkBlock("ai-" + i, st.id(), "#" + st.id(), st.minor(), l.date(),
                    l.startMin(), l.endMin(), brk, Shift.Status.NORMAL));
        }
        return blocks;
    }

    /** 마지막 시도: 위반이 풀릴 때까지 위반에 걸린 줄을 하나씩 버린다. 버린 줄 수를 돌려준다. */
    private int dropUntilValid(AiContext ctx, List<AcceptedLine> lines) {
        int removed = 0;
        while (!lines.isEmpty()) {
            List<ShiftValidator.Violation> vs = collectViolations(ctx, lines);
            if (vs.isEmpty()) break;
            List<String> ids = vs.get(0).blockIds();
            if (ids.isEmpty()) break; // 호출한 쪽이 다시 검증해 남은 위반을 처리한다
            int index = Integer.parseInt(ids.get(ids.size() - 1).substring("ai-".length()));
            log.warn("AI line dropped: storeId={} month={} reason={}", ctx.storeId(), ctx.month(), vs.get(0).message());
            lines.remove(index);
            removed++;
        }
        return removed;
    }

    /** 테스트에서 바꿔 끼울 수 있게 분리했다. */
    List<ShiftValidator.Violation> collectViolations(AiContext ctx, List<AcceptedLine> lines) {
        return ShiftValidator.collect(toBlocks(ctx, lines));
    }
}