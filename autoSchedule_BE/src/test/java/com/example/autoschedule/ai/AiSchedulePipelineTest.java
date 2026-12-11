package com.example.autoschedule.ai;

import com.example.autoschedule.ai.AiContext.PartInfo;
import com.example.autoschedule.ai.AiContext.StaffInfo;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Weekday;
import com.example.autoschedule.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiSchedulePipelineTest {

    static final String VALID = "{\"shifts\":[{\"staffId\":1,\"date\":\"2026-11-02\",\"partId\":\"7\"}],\"notes\":\"ok\"}";
    static final String UNKNOWN_STAFF = "{\"shifts\":[{\"staffId\":1,\"date\":\"2026-11-02\",\"partId\":\"7\"},"
            + "{\"staffId\":99,\"date\":\"2026-11-02\",\"partId\":\"7\"}],\"notes\":\"\"}";

    /** Returns canned responses in order; repeats the last one. */
    static class FakeClient implements ScheduleAiClient {
        final Deque<String> replies;
        int calls;
        /** fake clock in ms, advanced by callMillis per call */
        long now;
        long callMillis;

        FakeClient(String... replies) {
            this.replies = new ArrayDeque<>(List.of(replies));
        }

        final List<java.time.Duration> timeouts = new ArrayList<>();

        @Override
        public String generate(String systemPrompt, List<Turn> turns, Map<String, Object> responseSchema,
                               java.time.Duration timeout) {
            timeouts.add(timeout);
            return generate(systemPrompt, turns, responseSchema);
        }

        @Override
        public String generate(String systemPrompt, List<Turn> turns, Map<String, Object> responseSchema) {
            calls++;
            now += callMillis;
            return replies.size() > 1 ? replies.poll() : replies.peek();
        }
    }

    static AiContext ctx() {
        StaffInfo staff = new StaffInfo(1, "a", false, false, 10_000, null, null, null, null,
                Map.of(Weekday.MON, List.of(7L)), Map.of(), Set.of());
        return new AiContext(1L, Store.Scale.UNDER_5, YearMonth.of(2026, 11), Map.of(1L, staff),
                Map.of(7L, new PartInfo(7, "open", 600, 840, 0)), Map.of(), List.of(),
                Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS, false);
    }

    static AiSchedulePipeline pipeline(FakeClient client) {
        return new AiSchedulePipeline(client, JsonMapper.builder().build(), Long.MAX_VALUE, () -> client.now);
    }

    @Test
    void overnightPartFitsOvernightStoreHours() {
        StaffInfo staff = new StaffInfo(1, "a", false, false, 10_000, null, null, null, null,
                Map.of(Weekday.MON, List.of(8L)), Map.of(), Set.of());
        AiContext c = new AiContext(1L, Store.Scale.UNDER_5, YearMonth.of(2026, 11), Map.of(1L, staff),
                Map.of(8L, new PartInfo(8, "night", 1320, 1560, 0)),
                Map.of(Weekday.MON, new AiContext.DayHours(600, 1560)), List.of(),
                Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS, false);
        var r = pipeline(new FakeClient(VALID.replace("\"7\"", "\"8\""))).run(c);
        assertThat(r.lines()).extracting(AiSchedulePipeline.AcceptedLine::endMin).containsExactly(1560);
        assertThat(r.removedCount()).isZero();
    }

    @Test
    void validFirstReply() {
        var r = pipeline(new FakeClient(VALID)).run(ctx());
        assertThat(r.lines()).hasSize(1);
        assertThat(r.calls()).isEqualTo(1);
        assertThat(r.corrections()).isZero();
    }

    @Test
    void correctsOnceThenAccepts() {
        var r = pipeline(new FakeClient(UNKNOWN_STAFF, VALID)).run(ctx());
        assertThat(r.lines()).hasSize(1);
        assertThat(r.corrections()).isEqualTo(1);
        assertThat(r.removedCount()).isZero();
    }

    @Test
    void failedCorrectionKeepsTheFirstAnswerWithoutItsBadLines() {
        // 보정 요청의 답이 끊기면(클라이언트가 던진다) 전체를 실패시키지 않는다
        FakeClient client = new FakeClient(UNKNOWN_STAFF) {
            @Override
            public String generate(String systemPrompt, List<Turn> turns, Map<String, Object> responseSchema) {
                if (calls >= 1) throw new ApiException(HttpStatus.BAD_GATEWAY, "끊김");
                return super.generate(systemPrompt, turns, responseSchema);
            }
        };
        var r = pipeline(client).run(ctx());
        assertThat(r.lines()).hasSize(1);
        assertThat(r.removedCount()).isEqualTo(1);
    }

    @Test
    void failedFirstCallStillFails() {
        FakeClient client = new FakeClient(VALID) {
            @Override
            public String generate(String systemPrompt, List<Turn> turns, Map<String, Object> responseSchema) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "끊김");
            }
        };
        assertThatThrownBy(() -> pipeline(client).run(ctx())).isInstanceOf(ApiException.class);
    }

    @Test
    void dropsBadLinesAfterMaxCorrections() {
        FakeClient client = new FakeClient(UNKNOWN_STAFF);
        var r = pipeline(client).run(ctx());
        assertThat(r.lines()).hasSize(1);
        assertThat(r.removedCount()).isEqualTo(1);
        assertThat(client.calls).isEqualTo(1 + AiSchedulePipeline.MAX_CORRECTIONS);
    }

    @Test
    void stopsCorrectingWhenBudgetIsSpent() {
        FakeClient client = new FakeClient(UNKNOWN_STAFF);
        client.callMillis = 100_000;
        var r = new AiSchedulePipeline(client, JsonMapper.builder().build(), 200_000, () -> client.now).run(ctx());
        assertThat(client.calls).isEqualTo(2); // 0s -> 100s (100s left >= 90s, correct once) -> 200s (stop)
        assertThat(r.corrections()).isEqualTo(1);
        assertThat(r.lines()).hasSize(1);
        assertThat(r.removedCount()).isEqualTo(1);
    }

    @Test
    void doesNotStartCorrectionWhenLessThanMinimumRemains() {
        FakeClient client = new FakeClient(UNKNOWN_STAFF);
        client.callMillis = 100_000;
        var p = new AiSchedulePipeline(client, JsonMapper.builder().build(),
                100_000 + AiSchedulePipeline.MIN_REMAINING_MILLIS - 1, () -> client.now);
        p.run(ctx());
        assertThat(client.calls).isEqualTo(1);
    }

    @Test
    void laterCallsGetRemainingBudgetAsTimeoutButTheFirstDoesNot() {
        FakeClient client = new FakeClient(UNKNOWN_STAFF);
        client.callMillis = 10_000;
        new AiSchedulePipeline(client, JsonMapper.builder().build(), 150_000, () -> client.now).run(ctx());
        assertThat(client.timeouts).containsExactly(java.time.Duration.ofMillis(140_000), java.time.Duration.ofMillis(130_000));
    }

    @Test
    void unparsableReplyIsNotRetriedWhenLessThanMinimumRemains() {
        FakeClient client = new FakeClient("not json");
        client.callMillis = 100_000;
        var p = new AiSchedulePipeline(client, JsonMapper.builder().build(),
                100_000 + AiSchedulePipeline.MIN_REMAINING_MILLIS - 1, () -> client.now);
        assertThatThrownBy(() -> p.run(ctx())).isInstanceOf(com.example.autoschedule.exception.ApiException.class);
        assertThat(client.calls).isEqualTo(1);
    }

    @Test
    void failsWith422WhenViolationsRemainThatCannotBeDropped() {
        FakeClient client = new FakeClient(UNKNOWN_STAFF);
        var p = new AiSchedulePipeline(client, JsonMapper.builder().build(), Long.MAX_VALUE, () -> client.now) {
            @Override
            List<com.example.autoschedule.service.ShiftValidator.Violation> collectViolations(AiContext c,
                    List<AcceptedLine> lines) {
                return lines.isEmpty() ? List.of() : List.of(new com.example.autoschedule.service.ShiftValidator.Violation(
                        org.springframework.http.HttpStatus.CONFLICT, "no block ids", List.of()));
            }
        };
        assertThatThrownBy(() -> p.run(ctx())).isInstanceOfSatisfying(com.example.autoschedule.exception.ApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY));
    }

    @Test
    void unparsableReplyIsRetriedOnce() {
        FakeClient client = new FakeClient("not json", VALID);
        var r = pipeline(client).run(ctx());
        assertThat(r.lines()).hasSize(1);
        assertThat(client.calls).isEqualTo(2);
    }

    static AiContext ctxWithDayOff(LocalDate off) {
        StaffInfo staff = new StaffInfo(1, "a", false, false, 10_000, null, null, null, null,
                Map.of(Weekday.MON, List.of(7L)), Map.of(), Set.of(off));
        return new AiContext(1L, Store.Scale.UNDER_5, YearMonth.of(2026, 11), Map.of(1L, staff),
                Map.of(7L, new PartInfo(7, "open", 600, 840, 0)), Map.of(), List.of(),
                Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS, false);
    }

    @Test
    void dropsLinesOnDayOff() {
        // 11-02(월)은 휴무 요청일, 11-09(월)은 평일 근무
        String reply = "{\"shifts\":[{\"staffId\":1,\"date\":\"2026-11-02\",\"partId\":\"7\"},"
                + "{\"staffId\":1,\"date\":\"2026-11-09\",\"partId\":\"7\"}],\"notes\":\"\"}";
        var client = new FakeClient(reply);
        var r = pipeline(client).run(ctxWithDayOff(LocalDate.of(2026, 11, 2)));
        assertThat(r.lines()).extracting(AiSchedulePipeline.AcceptedLine::date).containsExactly(LocalDate.of(2026, 11, 9));
        assertThat(r.removedCount()).isEqualTo(1);
    }

    @Test
    void promptListsDayOffWithinPeriodOnly() {
        var ctx = ctxWithDayOff(LocalDate.of(2026, 11, 2));
        var staff = ctx.staff().get(1L);
        var withOutside = new StaffInfo(1, "a", false, false, 10_000, null, null, null, null, staff.partsByDay(),
                staff.fixedByDay(), Set.of(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 12, 24)));
        var c = new AiContext(1L, ctx.scale(), ctx.month(), Map.of(1L, withOutside), ctx.parts(), ctx.hours(), ctx.demand(),
                ctx.weeklyHolidayPay(), ctx.priority(), false);
        assertThat(AiPromptBuilder.buildInput(c).staff().get(0).daysOff()).containsExactly("2026-11-02");
    }
}
