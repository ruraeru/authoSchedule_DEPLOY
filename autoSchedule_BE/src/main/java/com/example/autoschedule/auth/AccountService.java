package com.example.autoschedule.auth;

import com.example.autoschedule.entity.User;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.CoverRequestRepository;
import com.example.autoschedule.repository.ScheduleRepository;
import com.example.autoschedule.repository.StoreRepository;
import com.example.autoschedule.repository.TemplateRepository;
import com.example.autoschedule.repository.UserRepository;
import com.example.autoschedule.repository.WorkerRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;

/** 비밀번호 변경·재설정과 탈퇴. */
@Slf4j
@Service
public class AccountService {

    static final Duration RESET_TTL = Duration.ofMinutes(30);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository resetTokenRepository;
    private final StoreRepository storeRepository;
    private final ScheduleRepository scheduleRepository;
    private final TemplateRepository templateRepository;
    private final WorkerRepository workerRepository;
    private final CoverRequestRepository coverRequestRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginThrottle throttle;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final String mailHost;
    private final String mailFrom;
    private final String publicUrl;

    public AccountService(UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                          PasswordResetTokenRepository resetTokenRepository, StoreRepository storeRepository,
                          ScheduleRepository scheduleRepository, TemplateRepository templateRepository,
                          WorkerRepository workerRepository, CoverRequestRepository coverRequestRepository,
                          PasswordEncoder passwordEncoder, LoginThrottle throttle,
                          ObjectProvider<JavaMailSender> mailSender,
                          @Value("${spring.mail.host:}") String mailHost,
                          @Value("${app.mail.from:}") String mailFrom,
                          @Value("${spring.mail.username:}") String mailUser,
                          @Value("${app.public-url:}") String publicUrl) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.resetTokenRepository = resetTokenRepository;
        this.storeRepository = storeRepository;
        this.scheduleRepository = scheduleRepository;
        this.templateRepository = templateRepository;
        this.workerRepository = workerRepository;
        this.coverRequestRepository = coverRequestRepository;
        this.passwordEncoder = passwordEncoder;
        this.throttle = throttle;
        this.mailSender = mailSender;
        this.mailHost = mailHost;
        this.mailFrom = mailFrom.isBlank() ? mailUser : mailFrom;
        this.publicUrl = publicUrl;
    }

    /** 바꾸면 모든 기기에서 로그아웃된다(지금 기기는 화면이 다시 로그인시킨다). */
    @Transactional
    public void changePassword(Long userId, String current, String next) {
        User user = verified(userId, current);
        user.setPasswordHash(passwordEncoder.encode(next));
        refreshTokenRepository.deleteByUserId(userId);
    }

    /** 탈퇴: 매장, 구성원, 근무표, 템플릿까지 모두 지운다. 되돌릴 수 없다. */
    @Transactional
    public void delete(Long userId, String password) {
        User user = verified(userId, password);
        storeRepository.findByUserId(userId).ifPresent(store -> {
            // FK 순서: 근무(파트·구성원 참조) → 근무표·템플릿 → 구성원(가능 파트 참조) → 매장(파트)
            coverRequestRepository.deleteByStoreId(store.getId()); // FK 는 없지만 사유 글이 남지 않게 지운다
            scheduleRepository.deleteAll(scheduleRepository.findByStoreIdOrderByTargetYearMonthDesc(store.getId()));
            templateRepository.deleteAll(templateRepository.findByStoreIdOrderByCreatedAtDesc(store.getId()));
            scheduleRepository.flush();
            workerRepository.deleteAll(workerRepository.findByStoreIdOrderById(store.getId()));
            workerRepository.flush();
            storeRepository.delete(store);
            storeRepository.flush();
        });
        refreshTokenRepository.deleteByUserId(userId);
        resetTokenRepository.deleteByUserId(userId);
        userRepository.delete(user);
        log.info("account deleted: userId={}", userId);
    }

    /** 가입된 이메일이면 30분짜리 링크를 메일로 보낸다. 없는 이메일이어도 호출한 쪽에는 차이를 알리지 않는다. */
    @Transactional
    public void requestReset(String rawEmail) {
        User user = userRepository.findByEmail(rawEmail.trim().toLowerCase()).orElse(null);
        if (user == null) {
            return;
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        resetTokenRepository.deleteByUserId(user.getId()); // 링크는 가장 최근 것 하나만 유효
        resetTokenRepository.flush();
        resetTokenRepository.save(new PasswordResetToken(user.getId(), hash(token), Instant.now().plus(RESET_TTL)));
        send(user.getEmail(), publicUrl + "/reset-password?token=" + token);
    }

    @Transactional
    public void confirmReset(String token, String newPassword) {
        PasswordResetToken stored = resetTokenRepository.findByTokenHash(hash(token))
                .filter(t -> t.getExpiresAt().isAfter(Instant.now()))
                .orElseThrow(() -> ApiException.badRequest("링크가 만료되었거나 올바르지 않습니다. 재설정을 다시 요청해 주세요."));
        User user = userRepository.findById(stored.getUserId())
                .orElseThrow(() -> ApiException.badRequest("링크가 만료되었거나 올바르지 않습니다. 재설정을 다시 요청해 주세요."));
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        resetTokenRepository.deleteByUserId(user.getId());
        refreshTokenRepository.deleteByUserId(user.getId());
        throttle.reset(user.getEmail()); // 잠긴 계정도 재설정하면 바로 로그인할 수 있다
    }

    @Scheduled(cron = "0 10 4 * * *", zone = "Asia/Seoul")
    @Transactional
    public void purgeExpiredResetTokens() {
        resetTokenRepository.deleteExpired(Instant.now());
    }

    private User verified(Long userId, String password) {
        User user = userRepository.findById(userId).orElseThrow(() -> new AuthException("다시 로그인해 주세요."));
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw ApiException.badRequest("현재 비밀번호가 맞지 않습니다.");
        }
        return user;
    }

    /** 요청 스레드 밖에서 보낸다: SMTP 지연이 응답 시간으로 드러나면 가입 여부를 알 수 있다. */
    private void send(String to, String link) {
        JavaMailSender sender = mailHost.isBlank() ? null : mailSender.getIfAvailable();
        if (sender == null) {
            log.warn("password reset requested but mail is not configured (MAIL_HOST): nothing sent");
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(to);
        message.setSubject("[오토스케줄] 비밀번호 재설정");
        message.setText("아래 링크에서 새 비밀번호를 정해 주세요. 링크는 30분 동안 한 번만 쓸 수 있습니다.\n\n" + link
                + "\n\n요청한 적이 없다면 이 메일을 무시하세요. 비밀번호는 바뀌지 않습니다.");
        CompletableFuture.runAsync(() -> {
            try {
                sender.send(message);
            } catch (RuntimeException e) {
                log.error("password reset mail failed", e);
            }
        });
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
