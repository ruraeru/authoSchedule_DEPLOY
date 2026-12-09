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
import java.util.Optional;

@Component
public class JwtProvider {

    private final SecretKey key;
    private final Duration accessTtl;

    public JwtProvider(@Value("${jwt.secret}") String secret,
                       @Value("${jwt.access-ttl-seconds}") long accessTtlSeconds) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.accessTtl = Duration.ofSeconds(accessTtlSeconds);
    }

    public String createAccessToken(Long userId) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(userId))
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
     */
    public String createWorkerToken(Long workerId, String pinMark) {
        Date now = new Date();
        return Jwts.builder()
                .subject(WORKER + workerId)
                .claim("p", pinMark)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + WORKER_TTL.toMillis()))
                .signWith(key)
                .compact();
    }

    public record WorkerClaim(Long workerId, String pinMark) {}

    public Optional<WorkerClaim> parseWorker(String token) {
        try {
            var claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            String sub = claims.getSubject();
            if (sub == null || !sub.startsWith(WORKER)) {
                return Optional.empty();
            }
            return Optional.of(new WorkerClaim(Long.valueOf(sub.substring(WORKER.length())), claims.get("p", String.class)));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public long accessTtlSeconds() {
        return accessTtl.toSeconds();
    }

    /** Returns the user id, or empty if the token is invalid or expired. */
    public Optional<Long> parseUserId(String token) {
        try {
            String sub = Jwts.parser().verifyWith(key).build()
                    .parseSignedClaims(token).getPayload().getSubject();
            return Optional.of(Long.valueOf(sub));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
