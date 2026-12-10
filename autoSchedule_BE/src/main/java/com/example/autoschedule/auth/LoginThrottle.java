package com.example.autoschedule.auth;

import com.example.autoschedule.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 로그인 실패 제한(429). 이메일별: 15분 안에 5번 틀리면 그 15분이 끝날 때까지 막는다.
 * IP별({@link Kind}): 로그인·리프레시 실패 20번/10분, 가입 시도 5번/1시간.
 * shortcut: 서버 메모리에만 있어 재시작하면 초기화되고 인스턴스끼리 공유되지 않는다. 여러 대로 늘리면 Redis 등으로 옮긴다.
 */
@Component
public class LoginThrottle {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);
    /** 맵 크기 상한. 넘으면 만료된 항목을 지우고, 그래도 가득 차 있으면 새 키는 기록하지 않는다. */
    static final int MAX_KEYS = 10_000;

    public enum Kind {
        LOGIN(20, Duration.ofMinutes(10), "로그인 시도가 너무 많습니다. %d분 뒤 다시 시도하세요."),
        REFRESH(20, Duration.ofMinutes(10), "요청이 너무 많습니다. %d분 뒤 다시 시도하세요."),
        PIN(30, Duration.ofMinutes(10), "시도가 너무 많습니다. %d분 뒤 다시 시도하세요."),
        RESET(5, Duration.ofHours(1), "요청이 너무 많습니다. %d분 뒤 다시 시도하세요."),
        VERIFY(20, Duration.ofMinutes(10), "요청이 너무 많습니다. %d분 뒤 다시 시도하세요."),
        /** 인증 메일 다시 보내기. IP 가 아니라 사용자별로 센다(키 "u{id}"): 1분에 한 번, 하루 5번 */
        RESEND(1, Duration.ofMinutes(1), "인증 메일은 1분에 한 번만 보낼 수 있습니다. %d분 뒤 다시 시도하세요."),
        RESEND_DAY(5, Duration.ofHours(24), "오늘 보낼 수 있는 인증 메일을 모두 보냈습니다. 내일 다시 시도하세요."),
        SIGNUP(5, Duration.ofHours(1), "가입 시도가 너무 많습니다. %d분 뒤 다시 시도하세요.");

        final int max;
        final Duration window;
        /** %d 가 있으면 풀릴 때까지 남은 분으로 채운다 */
        final String message;

        Kind(int max, Duration window, String message) {
            this.max = max;
            this.window = window;
            this.message = message;
        }
    }

    private record Window(int failures, Instant end) {}

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginThrottle() {
        this(Clock.systemUTC());
    }

    LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    public void checkAllowed(String email) {
        check("e:" + email, MAX_FAILURES, "로그인 시도가 너무 많습니다. %d분 뒤 다시 시도하세요.");
    }

    public void recordFailure(String email) {
        record("e:" + email, WINDOW);
    }

    public void reset(String email) {
        windows.remove("e:" + email);
    }

    public void checkIp(Kind kind, String ip) {
        check(kind + ":" + ip, kind.max, kind.message);
    }

    public void recordIpFailure(Kind kind, String ip) {
        record(kind + ":" + ip, kind.window);
    }

    int size() {
        return windows.size();
    }

    private void check(String key, int max, String message) {
        Window w = windows.get(key);
        if (w != null && !expired(w) && w.failures() >= max) {
            // 남은 시간은 올림한 분: 실제로 풀리는 시각보다 이르게 말하지 않는다
            long minutes = Math.max(1, (Duration.between(clock.instant(), w.end()).toSeconds() + 59) / 60);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, String.format(message, minutes));
        }
    }

    private void record(String key, Duration window) {
        if (windows.size() >= MAX_KEYS) windows.values().removeIf(this::expired); // 없는 키로 맵을 키우는 것 방지
        if (windows.size() >= MAX_KEYS && !windows.containsKey(key)) return;
        windows.compute(key, (k, w) -> w == null || expired(w)
                ? new Window(1, clock.instant().plus(window)) : new Window(w.failures() + 1, w.end()));
    }

    private boolean expired(Window w) {
        return !clock.instant().isBefore(w.end());
    }
}
