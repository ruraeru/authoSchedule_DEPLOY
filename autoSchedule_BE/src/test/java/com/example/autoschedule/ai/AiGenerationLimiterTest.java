package com.example.autoschedule.ai;

import com.example.autoschedule.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiGenerationLimiterTest {

    static HttpStatus statusOf(Runnable r) {
        try {
            r.run();
            return null;
        } catch (ApiException e) {
            return e.getStatus();
        }
    }

    @Test
    void sameStoreTwiceAtOnceIs409AndReleasedAfterwards() {
        AiGenerationLimiter l = new AiGenerationLimiter(2, 20);
        HttpStatus[] inner = new HttpStatus[1];
        l.run(1L, () -> {
            inner[0] = statusOf(() -> l.run(1L, () -> "x"));
            return "a";
        });
        assertThat(inner[0]).isEqualTo(HttpStatus.CONFLICT);
        assertThat(l.run(1L, () -> "b")).isEqualTo("b");
    }

    @Test
    void releasesStoreAndPermitWhenRunThrows() {
        AiGenerationLimiter l = new AiGenerationLimiter(1, 20);
        assertThatThrownBy(() -> l.run(1L, () -> { throw new IllegalStateException(); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(l.run(1L, () -> "ok")).isEqualTo("ok");
    }

    @Test
    void noFreePermitIs503AndMessageIsKorean() {
        AiGenerationLimiter l = new AiGenerationLimiter(1, 20);
        ApiException[] inner = new ApiException[1];
        l.run(1L, () -> {
            try {
                l.run(2L, () -> "x");
            } catch (ApiException e) {
                inner[0] = e;
            }
            return "a";
        });
        assertThat(inner[0].getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(inner[0].getMessage()).isEqualTo("지금 생성 요청이 많습니다. 잠시 후 다시 시도해 주세요.");
        assertThat(l.run(2L, () -> "ok")).isEqualTo("ok"); // 거절된 쪽이 매장 표시를 남기지 않는다
    }

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-05T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void dailyCapPerStoreResetsNextDay() {
        MutableClock clock = new MutableClock();
        AiGenerationLimiter l = new AiGenerationLimiter(2, 2, clock);
        l.run(1L, () -> "1");
        l.run(1L, () -> "2");
        assertThat(statusOf(() -> l.run(1L, () -> "3"))).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(l.run(2L, () -> "other store")).isEqualTo("other store");
        clock.now = clock.now.plusSeconds(86_400);
        assertThat(l.run(1L, () -> "next day")).isEqualTo("next day");
    }
}
