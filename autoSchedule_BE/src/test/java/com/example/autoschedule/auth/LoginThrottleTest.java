package com.example.autoschedule.auth;

import com.example.autoschedule.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginThrottleTest {

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-11-05T00:00:00Z");

        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void blocksAfterMaxFailuresUntilWindowEnds() {
        MutableClock clock = new MutableClock();
        LoginThrottle t = new LoginThrottle(clock);
        for (int i = 0; i < LoginThrottle.MAX_FAILURES - 1; i++) t.recordFailure("a@x");
        assertThatCode(() -> t.checkAllowed("a@x")).doesNotThrowAnyException();

        t.recordFailure("a@x");
        assertThatThrownBy(() -> t.checkAllowed("a@x")).isInstanceOfSatisfying(ApiException.class,
                e -> org.assertj.core.api.Assertions.assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        assertThatCode(() -> t.checkAllowed("b@x")).doesNotThrowAnyException();

        clock.now = clock.now.plus(LoginThrottle.WINDOW).plus(Duration.ofSeconds(1));
        assertThatCode(() -> t.checkAllowed("a@x")).doesNotThrowAnyException();
    }

    @Test
    void ipLimitsApplyPerKindAndExpire() {
        MutableClock clock = new MutableClock();
        LoginThrottle t = new LoginThrottle(clock);
        for (int i = 0; i < 19; i++) t.recordIpFailure(LoginThrottle.Kind.LOGIN, "1.1.1.1");
        assertThatCode(() -> t.checkIp(LoginThrottle.Kind.LOGIN, "1.1.1.1")).doesNotThrowAnyException();
        t.recordIpFailure(LoginThrottle.Kind.LOGIN, "1.1.1.1");
        assertThatThrownBy(() -> t.checkIp(LoginThrottle.Kind.LOGIN, "1.1.1.1")).isInstanceOfSatisfying(ApiException.class,
                e -> org.assertj.core.api.Assertions.assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        assertThatCode(() -> t.checkIp(LoginThrottle.Kind.REFRESH, "1.1.1.1")).doesNotThrowAnyException();
        assertThatCode(() -> t.checkIp(LoginThrottle.Kind.LOGIN, "2.2.2.2")).doesNotThrowAnyException();

        clock.now = clock.now.plus(Duration.ofMinutes(11));
        assertThatCode(() -> t.checkIp(LoginThrottle.Kind.LOGIN, "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void signupAllowsFivePerHourPerIp() {
        MutableClock clock = new MutableClock();
        LoginThrottle t = new LoginThrottle(clock);
        for (int i = 0; i < 5; i++) {
            t.checkIp(LoginThrottle.Kind.SIGNUP, "1.1.1.1");
            t.recordIpFailure(LoginThrottle.Kind.SIGNUP, "1.1.1.1");
        }
        assertThatThrownBy(() -> t.checkIp(LoginThrottle.Kind.SIGNUP, "1.1.1.1")).isInstanceOf(ApiException.class);
        clock.now = clock.now.plus(Duration.ofMinutes(61));
        assertThatCode(() -> t.checkIp(LoginThrottle.Kind.SIGNUP, "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void mapStaysBounded() {
        LoginThrottle t = new LoginThrottle(new MutableClock());
        for (int i = 0; i < LoginThrottle.MAX_KEYS + 500; i++) t.recordFailure("u" + i + "@x");
        org.assertj.core.api.Assertions.assertThat(t.size()).isLessThanOrEqualTo(LoginThrottle.MAX_KEYS);
    }

    @Test
    void resetClearsFailures() {
        LoginThrottle t = new LoginThrottle(new MutableClock());
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) t.recordFailure("a@x");
        t.reset("a@x");
        assertThatCode(() -> t.checkAllowed("a@x")).doesNotThrowAnyException();
    }

    @Test
    void theLockMessageSaysHowManyMinutesAreLeft() {
        MutableClock clock = new MutableClock();
        LoginThrottle t = new LoginThrottle(clock);
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) t.recordFailure("a@x");
        assertThatThrownBy(() -> t.checkAllowed("a@x"))
                .hasMessage("로그인 시도가 너무 많습니다. " + LoginThrottle.WINDOW.toMinutes() + "분 뒤 다시 시도하세요.");

        clock.now = clock.now.plus(Duration.ofSeconds(61));
        assertThatThrownBy(() -> t.checkAllowed("a@x"))
                .hasMessage("로그인 시도가 너무 많습니다. " + (LoginThrottle.WINDOW.toMinutes() - 1) + "분 뒤 다시 시도하세요.");

        for (int i = 0; i < 30; i++) t.recordIpFailure(LoginThrottle.Kind.PIN, "1.1.1.1");
        assertThatThrownBy(() -> t.checkIp(LoginThrottle.Kind.PIN, "1.1.1.1"))
                .hasMessage("시도가 너무 많습니다. 10분 뒤 다시 시도하세요.");
        for (int i = 0; i < 5; i++) t.recordIpFailure(LoginThrottle.Kind.RESEND_DAY, "u1");
        assertThatThrownBy(() -> t.checkIp(LoginThrottle.Kind.RESEND_DAY, "u1"))
                .hasMessage("오늘 보낼 수 있는 인증 메일을 모두 보냈습니다. 내일 다시 시도하세요.");
    }
}
