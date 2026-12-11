package com.example.autoschedule.ai;

import com.example.autoschedule.exception.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

/**
 * AI 생성 한 번이 스레드를 몇 분 잡으므로 (a) 매장당 동시 1건, (b) 서버 전체 동시 N건, (c) 계정(사용자)당 하루 상한을 둔다.
 * 하루 상한은 매장이 아니라 계정으로 센다: 매장을 여러 개 만들어도 늘지 않는다.
 * DB 트랜잭션 밖에서만 부른다(락을 쥔 채로 기다리지 않게).
 */
@Slf4j
@Component
public class AiGenerationLimiter {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private record Day(LocalDate date, int count) {}

    private final Semaphore permits;
    private final int dailyCap;
    private final Clock clock;
    private final Set<Long> running = ConcurrentHashMap.newKeySet();
    // shortcut: 메모리 카운터라 재시작하면 초기화된다, 요금제 한도를 붙일 때 DB로 옮긴다
    private final Map<Long, Day> daily = new ConcurrentHashMap<>(); // 사용자 id → 오늘 횟수

    @Autowired
    public AiGenerationLimiter(@Value("${ai.max-concurrent-generations:2}") int maxConcurrent,
                               @Value("${ai.daily-cap-per-store:20}") int dailyCap) {
        this(maxConcurrent, dailyCap, Clock.system(ZONE));
    }

    AiGenerationLimiter(int maxConcurrent, int dailyCap, Clock clock) {
        this.permits = new Semaphore(Math.max(1, maxConcurrent));
        this.dailyCap = dailyCap;
        this.clock = clock;
    }

    private static ApiException capReached(long userId, long storeId) {
        log.warn("AI generation daily cap reached: userId={}, storeId={}", userId, storeId);
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "오늘 근무표를 만들 수 있는 횟수를 모두 썼습니다. 내일 다시 시도해 주세요.");
    }

    public <T> T run(long userId, long storeId, Supplier<T> work) {
        acquire(userId, storeId);
        try {
            return work.get();
        } finally {
            release(storeId);
        }
    }

    /**
     * 자리를 잡는다. 거절이면 던지고 아무것도 남기지 않는다. 잡았으면 일이 끝난 뒤 release 를 꼭 한 번 부른다.
     * 거절은 요청 스레드에서 바로 알리고 일은 다른 스레드에서 할 때 run 대신 쓴다.
     */
    public void acquire(long userId, long storeId) {
        LocalDate today = LocalDate.now(clock);
        Day d = daily.get(userId);
        if (d != null && d.date().equals(today) && d.count() >= dailyCap) throw capReached(userId, storeId);
        if (!running.add(storeId)) {
            throw ApiException.conflict("이미 근무표를 생성하고 있습니다. 끝난 뒤 다시 시도해 주세요.");
        }
        try {
            if (!permits.tryAcquire()) {
                log.warn("AI generation rejected: no free permit, storeId={}", storeId);
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "지금 생성 요청이 많습니다. 잠시 후 다시 시도해 주세요.");
            }
            try {
                if (daily.size() > 10_000) daily.values().removeIf(v -> !v.date().equals(today));
                // 확인과 증가를 한 번에 한다: 여러 매장에서 동시에 눌러도 상한을 넘지 않는다
                daily.merge(userId, new Day(today, 1), (old, one) -> {
                    if (!old.date().equals(today)) return one;
                    if (old.count() >= dailyCap) throw capReached(userId, storeId);
                    return new Day(today, old.count() + 1);
                });
            } catch (RuntimeException e) {
                permits.release();
                throw e;
            }
        } catch (RuntimeException e) {
            running.remove(storeId);
            throw e;
        }
    }

    public void release(long storeId) {
        permits.release();
        running.remove(storeId);
    }
}
