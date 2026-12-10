package com.example.autoschedule.auth.jwt;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class JwtProvider {

    private final SecretKey key;
    private final Duration accessTtl;

    public JwtProvider(@Value("${jwt.secret}") String secret,
                       @Value("${jwt.access-ttl-seconds}") long accessTtlSeconds) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessTtl = Duration.ofSeconds(accessTtlSeconds);
    }

    private static final String ISSUED_MS = "ms";

    // shortcut: 서버 메모리에만 있어 재시작하면 사라지고 인스턴스끼리 공유되지 않는다(그때는 옛 액세스 토큰이 만료까지 산다), 여러 대로 늘리거나 재시작에도 지켜야 하면 users 컬럼이나 Redis 로 옮긴다.
    /** 사용자 id → 이 시각(ms)까지 발급된 액세스 토큰은 받지 않는다(비밀번호 변경·재설정·탈퇴) */
    private final Map<Long, Long> revokedUntil = new ConcurrentHashMap<>();

    /** 지금까지 발급된 이 사용자의 액세스 토큰을 모두 끊는다. 액세스 토큰 수명이 지난 항목은 더 볼 일이 없어 지운다. */
    public void revokeAccessTokens(Long userId) {
        long now = System.currentTimeMillis();
        revokedUntil.values().removeIf(until -> until < now - accessTtl.toMillis());
        revokedUntil.merge(userId, now, Math::max); // 시계가 뒤로 가도 기록을 낮추지 않는다
    }

    public String createAccessToken(Long userId) {
        Date now = new Date();
        // iat 는 초 단위라 끊은 직후 다시 로그인한 토큰을 가려낼 수 없다: ms 단위로 따로 싣고, 끊은 시각보다 반드시 뒤가 되게 한다
        long issuedMs = Math.max(now.getTime(), revokedUntil.getOrDefault(userId, 0L) + 1);
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim(ISSUED_MS, issuedMs)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + accessTtl.toMillis()))
                .signWith(key)
                .compact();
    }

    private static final String WORKER = "w:";
    private static final Duration WORKER_TTL = Duration.ofDays(30);

    /**
     * 알바생 링크용 토큰. subject 가 "w:{id}" 라서 parseUserId 가 받지 않는다(사장님 API 에 쓸 수 없다).
     * pinMark 는 PIN 해시의 끝부분: PIN 이 바뀌거나 지워지면 예전 토큰이 맞지 않게 된다.
     * codeMark 는 매장 링크 코드의 지문: 링크를 새로 만들면 예전 토큰이 맞지 않게 된다.
     */
    public String createWorkerToken(Long workerId, String pinMark, String codeMark) {
        Date now = new Date();
        return Jwts.builder()
                .subject(WORKER + workerId)
                .claim("p", pinMark)
                .claim("c", codeMark)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + WORKER_TTL.toMillis()))
                .signWith(key)
                .compact();
    }

    /** codeMark 는 이 값을 싣기 전에 발급된 토큰에는 없다(null): 받지 않는다 */
    public record WorkerClaim(Long workerId, String pinMark, String codeMark) {}

    public Optional<WorkerClaim> parseWorker(String token) {
        try {
            var claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            String sub = claims.getSubject();
            if (sub == null || !sub.startsWith(WORKER)) {
                return Optional.empty();
            }
            return Optional.of(new WorkerClaim(Long.valueOf(sub.substring(WORKER.length())), claims.get("p", String.class),
                    claims.get("c", String.class)));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public long accessTtlSeconds() {
        return accessTtl.toSeconds();
    }

    /** Returns the user id, or empty if the token is invalid, expired or revoked. */
    public Optional<Long> parseUserId(String token) {
        try {
            var claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            Long userId = Long.valueOf(claims.getSubject());
            Long until = revokedUntil.get(userId);
            if (until != null) {
                Long ms = claims.get(ISSUED_MS, Long.class);
                // ms 가 없는 예전 토큰은 iat(초, 내림)로 본다
                long issued = ms != null ? ms : claims.getIssuedAt() == null ? 0 : claims.getIssuedAt().getTime();
                if (issued <= until) return Optional.empty();
            }
            return Optional.of(userId);
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
