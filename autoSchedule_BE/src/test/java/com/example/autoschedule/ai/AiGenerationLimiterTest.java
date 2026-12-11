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
    void acquiredSlotBlocksTheStoreUntilReleased() {
        AiGenerationLimiter l = new AiGenerationLimiter(1, 20);
        l.acquire(9L, 1L);
        assertThat(statusOf(() -> l.acquire(9L, 1L))).isEqualTo(HttpStatus.CONFLICT);
        assertThat(statusOf(() -> l.acquire(8L, 2L))).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE); // 서버 전체 자리 1개
        l.release(1L);
        l.acquire(8L, 2L); // 거절된 쪽이 자리나 매장 표시를 남기지 않았다
        l.release(2L);
        l.acquire(9L, 1L);
    }

    @Test
    void sameStoreTwiceAtOnceIs409AndReleasedAfterwards() {
        AiGenerationLimiter l = new AiGenerationLimiter(2, 20);
        HttpStatus[] inner = new HttpStatus[1];
        l.run(9L, 1L, () -> {
            inner[0] = statusOf(() -> l.run(9L, 1L, () -> "x"));
            return "a";
        });
        assertThat(inner[0]).isEqualTo(HttpStatus.CONFLICT);
        assertThat(l.run(9L, 1L, () -> "b")).isEqualTo("b");
    }

    @Test
    void releasesStoreAndPermitWhenRunThrows() {
        AiGenerationLimiter l = new AiGenerationLimiter(1, 20);
        assertThatThrownBy(() -> l.run(9L, 1L, () -> { throw new IllegalStateException(); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(l.run(9L, 1L, () -> "ok")).isEqualTo("ok");
    }

    @Test
    void noFreePermitIs503AndMessageIsKorean() {
        AiGenerationLimiter l = new AiGenerationLimiter(1, 20);
        ApiException[] inner = new ApiException[1];
        l.run(9L, 1L, () -> {
            try {
                l.run(9L, 2L, () -> "x");
            } catch (ApiException e) {
                inner[0] = e;
            }
            return "a";
        });
        assertThat(inner[0].getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(inner[0].getMessage()).isEqualTo("지금 생성 요청이 많습니다. 잠시 후 다시 시도해 주세요.");
        assertThat(l.run(9L, 2L, () -> "ok")).isEqualTo("ok"); // 거절된 쪽이 매장 표시를 남기지 않는다
    }

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-05T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void dailyCapIsPerOwnerAcrossStoresAndResetsNextDay() {
        MutableClock clock = new MutableClock();
        AiGenerationLimiter l = new AiGenerationLimiter(2, 2, clock);
        // 사용자 9 의 매장 1, 2 가 하루 상한 하나를 나눠 쓴다
        l.run(9L, 1L, () -> "1");
        l.run(9L, 2L, () -> "2");
        assertThat(statusOf(() -> l.run(9L, 1L, () -> "3"))).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(statusOf(() -> l.run(9L, 3L, () -> "3"))).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        // 다른 사용자는 영향이 없다
        assertThat(l.run(8L, 4L, () -> "other owner")).isEqualTo("other owner");
        clock.now = clock.now.plusSeconds(86_400);
        assertThat(l.run(9L, 1L, () -> "next day")).isEqualTo("next day");
    }

    @Test
    void manyStoresAtOnceNeverPassTheDailyCap() throws Exception {
        AiGenerationLimiter l = new AiGenerationLimiter(8, 3);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger ran = new java.util.concurrent.atomic.AtomicInteger();
        java.util.List<Thread> threads = new java.util.ArrayList<>();
        for (long store = 1; store <= 8; store++) {
            long s = store;
            Thread t = new Thread(() -> {
                try {
                    go.await();
                    l.run(9L, s, ran::incrementAndGet);
                } catch (Exception ignored) {
                }
            });
            threads.add(t);
            t.start();
        }
        go.countDown();
        for (Thread t : threads) t.join();
        assertThat(ran.get()).isEqualTo(3);
    }

    @Test
    void twoStoresOfOneOwnerMayGenerateAtOnce() {
        AiGenerationLimiter l = new AiGenerationLimiter(2, 20);
        HttpStatus[] inner = new HttpStatus[1];
        l.run(9L, 1L, () -> {
            inner[0] = statusOf(() -> l.run(9L, 2L, () -> "x"));
            return "a";
        });
        assertThat(inner[0]).isNull();
    }
}
