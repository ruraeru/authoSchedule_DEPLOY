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

    // 11월 2026 월요일: 2, 9, 16, 23, 30
    static final String VALID = "{\"rows\":[\"MON 1 7\"],\"notes\":\"ok\"}";
    static final String UNKNOWN_STAFF = "{\"rows\":[\"MON 1 7\",\"MON 99 7\"],\"notes\":\"\"}";
    static final List<LocalDate> MONDAYS = List.of(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 9),
            LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 30));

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
        var r = pipeline(new FakeClient(VALID.replace("MON 1 7", "MON 1 8"))).run(c);
        assertThat(r.lines()).extracting(AiSchedulePipeline.AcceptedLine::endMin).containsOnly(1560).hasSize(5);
        assertThat(r.removedCount()).isZero();
    }

    @Test
    void weeklyPatternIsRepeatedOnEveryMatchingWeekday() {
        var r = pipeline(new FakeClient(VALID)).run(ctx());
        assertThat(r.lines()).extracting(AiSchedulePipeline.AcceptedLine::date).containsExactlyElementsOf(MONDAYS);
        assertThat(r.aiLines()).isEqualTo(5);
        assertThat(r.calls()).isEqualTo(1);
        // 수요가 없으면 파트마다 하루 1명: 11월 30일 중 월요일 5일만 채울 수 있다
        assertThat(r.unfilledCount()).isEqualTo(25);
    }

    @Test
    void ruleGeneratorFillsWhatAiLeftEmpty() {
        var r = pipeline(new FakeClient("{\"rows\":[],\"notes\":\"\"}")).run(ctx());
        assertThat(r.lines()).extracting(AiSchedulePipeline.AcceptedLine::date).containsExactlyElementsOf(MONDAYS);
        assertThat(r.aiLines()).isZero();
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
    void dropsBadLinesWithoutAskingAgain() {
        FakeClient client = new FakeClient(UNKNOWN_STAFF);
        var r = pipeline(client).run(ctx());
        assertThat(r.lines()).hasSize(5);
        assertThat(r.removedCount()).isEqualTo(5); // #99 를 월요일 5일에 펼친 줄
        assertThat(client.calls).isEqualTo(1);
    }

    @Test
    void malformedRowsAreDropped() {
        var r = pipeline(new FakeClient("{\"rows\":[\"MON 1 7\",\"XYZ 1 7\",\"MON x 7\",\"MON 1\"],\"notes\":\"\"}")).run(ctx());
        assertThat(r.lines()).hasSize(5);
        assertThat(r.removedCount()).isEqualTo(3);
    }

    @Test
    void fixedHoursStaffArePlacedByServerAndNotSentToAi() {
        StaffInfo part = new StaffInfo(1, "a", false, false, 10_000, null, null, null, null,
                Map.of(Weekday.MON, List.of(7L)), Map.of(), Set.of());
        StaffInfo full = new StaffInfo(2, "b", true, false, 12_000, null, 40, null, null,
                Map.of(), Map.of(Weekday.MON, new int[]{540, 1080}), Set.of(LocalDate.of(2026, 11, 9)));
        AiContext c = new AiContext(1L, Store.Scale.UNDER_5, YearMonth.of(2026, 11), Map.of(1L, part, 2L, full),
                Map.of(7L, new PartInfo(7, "open", 600, 840, 0)), Map.of(), List.of(),
                Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS, false);
        assertThat(AiPromptBuilder.buildInput(c).staff()).extracting(AiPromptBuilder.StaffIn::id).containsExactly(1L);
        // AI 가 고정 직원 줄을 써도 버리고(휴무 요청일 11/9 를 뺀 4줄), 서버가 그 월요일들에 고정 시각으로 깐다
        var r = pipeline(new FakeClient("{\"rows\":[\"MON 1 7\",\"MON 2 09:00-18:00\"],\"notes\":\"\"}")).run(c);
        assertThat(r.lines()).filteredOn(l -> l.staffId() == 2).extracting(AiSchedulePipeline.AcceptedLine::date)
                .containsExactly(LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 23),
                        LocalDate.of(2026, 11, 30));
        assertThat(r.lines()).filteredOn(l -> l.staffId() == 1).hasSize(5);
        assertThat(r.removedCount()).isEqualTo(4);
    }

    @Test
    void retryAfterUnparsableReplyGetsRemainingBudgetAsTimeoutButTheFirstCallDoesNot() {
        FakeClient client = new FakeClient("not json", VALID);
        client.callMillis = 10_000;
        new AiSchedulePipeline(client, JsonMapper.builder().build(), 150_000, () -> client.now).run(ctx());
        assertThat(client.timeouts).containsExactly(java.time.Duration.ofMillis(140_000));
    }

    @Test
    void unparsableReplyIsNotRetriedWhenLessThanMinimumRemains() {
        FakeClient client = new FakeClient("not json");
        client.callMillis = 100_000;
        var p = new AiSchedulePipeline(client, JsonMapper.builder().build(),
                100_000 + AiSchedulePipeline.MIN_REMAINING_MILLIS - 1, () -> client.now);
        assertThatThrownBy(() -> p.run(ctx())).isInstanceOf(ApiException.class);
        assertThat(client.calls).isEqualTo(1);
    }

    @Test
    void failsWith422WhenViolationsRemainThatCannotBeDropped() {
        FakeClient client = new FakeClient(VALID);
        var p = new AiSchedulePipeline(client, JsonMapper.builder().build(), Long.MAX_VALUE, () -> client.now) {
            @Override
            List<com.example.autoschedule.service.ShiftValidator.Violation> collectViolations(AiContext c,
                    List<AcceptedLine> lines) {
                return lines.isEmpty() ? List.of() : List.of(new com.example.autoschedule.service.ShiftValidator.Violation(
                        HttpStatus.CONFLICT, "no block ids", List.of()));
            }
        };
        assertThatThrownBy(() -> p.run(ctx())).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
    }

    @Test
    void unparsableReplyIsRetriedOnce() {
        FakeClient client = new FakeClient("not json", VALID);
        var r = pipeline(client).run(ctx());
        assertThat(r.lines()).hasSize(5);
        assertThat(client.calls).isEqualTo(2);
    }

    @Test
    void dayOffDatesAreSkippedWithoutCountingAsRemoved() {
        StaffInfo staff = new StaffInfo(1, "a", false, false, 10_000, null, null, null, null,
                Map.of(Weekday.MON, List.of(7L)), Map.of(), Set.of(LocalDate.of(2026, 11, 2)));
        AiContext c = new AiContext(1L, Store.Scale.UNDER_5, YearMonth.of(2026, 11), Map.of(1L, staff),
                Map.of(7L, new PartInfo(7, "open", 600, 840, 0)), Map.of(), List.of(),
                Schedule.WeeklyHolidayPay.ALLOW, Schedule.Priority.FAIRNESS, false);
        var r = pipeline(new FakeClient(VALID)).run(c);
        assertThat(r.lines()).extracting(AiSchedulePipeline.AcceptedLine::date).containsExactlyElementsOf(MONDAYS.subList(1, 5));
        assertThat(r.removedCount()).isZero();
    }
}
