package com.example.autoschedule.auth;

import com.example.autoschedule.auth.LoginThrottle.Kind;
import com.example.autoschedule.auth.jwt.JwtProvider;
import com.example.autoschedule.dto.UserDto;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.User;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.AttendanceRepository;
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
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;

/** 비밀번호 변경·재설정, 이메일 인증, 탈퇴. */
@Slf4j
@Service
public class AccountService {

    static final Duration RESET_TTL = Duration.ofMinutes(30);
    static final Duration VERIFY_TTL = Duration.ofHours(24);
    private static final String VERIFY_INVALID = "링크가 만료되었거나 이미 사용되었습니다. 이미 인증을 마쳤다면 그대로 쓰시면 됩니다."
            + " 아니라면 로그인한 뒤 인증 메일을 다시 받아 주세요.";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository resetTokenRepository;
    private final EmailVerificationTokenRepository verifyTokenRepository;
    private final StoreRepository storeRepository;
    private final ScheduleRepository scheduleRepository;
    private final TemplateRepository templateRepository;
    private final WorkerRepository workerRepository;
    private final CoverRequestRepository coverRequestRepository;
    private final AttendanceRepository attendanceRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginThrottle throttle;
    private final JwtProvider jwtProvider;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final String mailHost;
    private final String mailFrom;
    private final String publicUrl;

    public AccountService(UserRepository userRepository, RefreshTokenRepository refreshTokenRepository,
                          PasswordResetTokenRepository resetTokenRepository,
                          EmailVerificationTokenRepository verifyTokenRepository, StoreRepository storeRepository,
                          ScheduleRepository scheduleRepository, TemplateRepository templateRepository,
                          WorkerRepository workerRepository, CoverRequestRepository coverRequestRepository,
                          AttendanceRepository attendanceRepository,
                          PasswordEncoder passwordEncoder, LoginThrottle throttle, JwtProvider jwtProvider,
                          ObjectProvider<JavaMailSender> mailSender,
                          @Value("${spring.mail.host:}") String mailHost,
                          @Value("${app.mail.from:}") String mailFrom,
                          @Value("${spring.mail.username:}") String mailUser,
                          @Value("${app.public-url:}") String publicUrl) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.resetTokenRepository = resetTokenRepository;
        this.verifyTokenRepository = verifyTokenRepository;
        this.storeRepository = storeRepository;
        this.scheduleRepository = scheduleRepository;
        this.templateRepository = templateRepository;
        this.workerRepository = workerRepository;
        this.coverRequestRepository = coverRequestRepository;
        this.attendanceRepository = attendanceRepository;
        this.passwordEncoder = passwordEncoder;
        this.throttle = throttle;
        this.jwtProvider = jwtProvider;
        this.mailSender = mailSender;
        this.mailHost = mailHost;
        this.mailFrom = mailFrom.isBlank() ? mailUser : mailFrom;
        this.publicUrl = publicUrl;
    }

    /** 바꾸면 모든 기기에서 바로 로그아웃된다(지금 기기는 화면이 다시 로그인시킨다). */
    @Transactional
    public void changePassword(Long userId, String current, String next) {
        User user = verified(userId, current);
        user.setPasswordHash(passwordEncoder.encode(next));
        endSessions(userId);
    }

    /** 탈퇴: 모든 매장과 그 구성원, 근무표, 템플릿까지 지운다. 되돌릴 수 없다. */
    @Transactional
    public void delete(Long userId, String password) {
        userRepository.findWithLockById(userId); // 매장 추가·삭제와 같은 순서(사용자 행 먼저)로 잠근다
        User user = verified(userId, password);
        storeRepository.findByUserIdOrderByIdAsc(userId).forEach(this::purge);
        endSessions(userId);
        resetTokenRepository.deleteByUserId(userId);
        verifyTokenRepository.deleteByUserId(userId);
        userRepository.delete(user);
        log.info("account deleted: userId={}", userId);
    }

    /**
     * 매장 하나와 그 안의 구성원·근무표·템플릿·출퇴근 기록을 지운다. 마지막 매장은 남긴다(계정에는 매장이 하나는 있다).
     * 사용자 행 잠금이 먼저라 두 매장을 동시에 지워 0개가 되지 않는다. 매장 행 잠금은 진행 중인 생성·저장과 줄을 세운다.
     */
    @Transactional
    public void deleteStore(Long userId, Long storeId, String password) {
        userRepository.findWithLockById(userId);
        Store store = storeRepository.findWithLockByIdAndUserId(storeId, userId)
                .orElseThrow(() -> ApiException.notFound("매장을 찾을 수 없습니다."));
        verified(userId, password);
        if (storeRepository.countByUserId(userId) <= 1) {
            throw ApiException.conflict("마지막 매장은 삭제할 수 없습니다.");
        }
        purge(store);
        log.info("store deleted: userId={}, storeId={}", userId, storeId);
    }

    /** 매장 하나를 통째로 지우는 단 한 곳(탈퇴와 매장 삭제가 같이 쓴다). */
    private void purge(Store store) {
        // FK 순서: 근무(파트·구성원 참조) → 근무표·템플릿 → 구성원(가능 파트 참조) → 매장(파트)
        coverRequestRepository.deleteByStoreId(store.getId()); // FK 는 없지만 사유 글이 남지 않게 지운다
        attendanceRepository.deleteByStoreId(store.getId());
        scheduleRepository.deleteAll(scheduleRepository.findByStoreIdOrderByTargetYearMonthDesc(store.getId()));
        templateRepository.deleteAll(templateRepository.findByStoreIdOrderByCreatedAtDesc(store.getId()));
        scheduleRepository.flush();
        workerRepository.deleteAll(workerRepository.findByStoreIdOrderById(store.getId()));
        workerRepository.flush();
        storeRepository.delete(store);
        storeRepository.flush();
    }

    /** 가입된 이메일이면 30분짜리 링크를 메일로 보낸다. 없는 이메일이어도 호출한 쪽에는 차이를 알리지 않는다. */
    @Transactional
    public void requestReset(String rawEmail) {
        User user = userRepository.findByEmail(rawEmail.trim().toLowerCase()).orElse(null);
        if (user == null) {
            return;
        }
        String token = newToken();
        resetTokenRepository.deleteByUserId(user.getId()); // 링크는 가장 최근 것 하나만 유효
        resetTokenRepository.flush();
        resetTokenRepository.save(new PasswordResetToken(user.getId(), hash(token), Instant.now().plus(RESET_TTL)));
        send("password reset", user.getEmail(), "[오토스케줄] 비밀번호 재설정",
                "아래 링크에서 새 비밀번호를 정해 주세요. 링크는 30분 동안 한 번만 쓸 수 있습니다.\n\n"
                        + publicUrl + "/reset-password?token=" + token
                        + "\n\n요청한 적이 없다면 이 메일을 무시하세요. 비밀번호는 바뀌지 않습니다.");
    }

    @Transactional
    public void confirmReset(String token, String newPassword) {
        PasswordResetToken stored = resetTokenRepository.findByTokenHash(hash(token))
                .filter(t -> t.getExpiresAt().isAfter(Instant.now()))
                .orElseThrow(() -> ApiException.badRequest("링크가 만료되었거나 올바르지 않습니다. 재설정을 다시 요청해 주세요."));
        User user = userRepository.findById(stored.getUserId())
                .orElseThrow(() -> ApiException.badRequest("링크가 만료되었거나 올바르지 않습니다. 재설정을 다시 요청해 주세요."));
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        markVerified(user); // 재설정 메일을 받았으니 그 주소의 주인이다
        resetTokenRepository.deleteByUserId(user.getId());
        endSessions(user.getId());
        throttle.reset(user.getEmail()); // 잠긴 계정도 재설정하면 바로 로그인할 수 있다
    }

    /**
     * 가입 직후와 다시 보내기: 24시간짜리 인증 링크를 메일로 보낸다. 호출한 쪽의 트랜잭션 안에서 부른다.
     * 메일을 쓰지 않는 설치(MAIL_HOST 없음)에서는 끝낼 수 없는 안내가 뜨지 않게 바로 인증된 것으로 한다.
     */
    void startVerification(User user) {
        if (mailSender() == null) {
            markVerified(user);
            return;
        }
        String token = newToken();
        verifyTokenRepository.deleteByUserId(user.getId()); // 링크는 가장 최근 것 하나만 유효
        verifyTokenRepository.flush();
        verifyTokenRepository.save(new EmailVerificationToken(user.getId(), hash(token), Instant.now().plus(VERIFY_TTL)));
        send("email verification", user.getEmail(), "[오토스케줄] 이메일 인증",
                "오토스케줄에 가입해 주셔서 감사합니다. 아래 링크를 눌러 이메일 인증을 마쳐 주세요. 링크는 24시간 동안 한 번만 쓸 수 있습니다.\n\n"
                        + publicUrl + "/verify-email?token=" + token
                        + "\n\n가입한 적이 없다면 이 메일을 무시하세요.");
    }

    /** 링크의 토큰을 쓴다. 틀렸거나 끝났거나 이미 쓴 토큰은 구분하지 않고 같은 400 을 준다. */
    @Transactional
    public void verifyEmail(String token) {
        EmailVerificationToken stored = verifyTokenRepository.findByTokenHash(hash(token))
                .filter(t -> t.getExpiresAt().isAfter(Instant.now()))
                .orElseThrow(() -> ApiException.badRequest(VERIFY_INVALID));
        User user = userRepository.findById(stored.getUserId())
                .orElseThrow(() -> ApiException.badRequest(VERIFY_INVALID));
        markVerified(user);
    }

    /** 이미 인증했으면 아무것도 하지 않는다. 사용자별 1분에 한 번, 하루 5번(남의 주소로 메일을 쏟아붓지 못하게). */
    @Transactional
    public void resendVerification(Long userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new AuthException("다시 로그인해 주세요."));
        if (user.getEmailVerifiedAt() != null) {
            return;
        }
        String key = "u" + userId;
        throttle.checkIp(Kind.RESEND, key);
        throttle.checkIp(Kind.RESEND_DAY, key);
        throttle.recordIpFailure(Kind.RESEND, key);
        throttle.recordIpFailure(Kind.RESEND_DAY, key);
        startVerification(user);
    }

    /** 화면이 인증 여부를 다시 읽을 때 쓴다(다른 기기에서 링크를 눌렀을 수 있다). */
    @Transactional(readOnly = true)
    public UserDto.Response me(Long userId) {
        return UserDto.Response.from(userRepository.findById(userId).orElseThrow(() -> new AuthException("다시 로그인해 주세요.")));
    }

    @Scheduled(cron = "0 10 4 * * *", zone = "Asia/Seoul")
    @Transactional
    public void purgeExpiredResetTokens() {
        resetTokenRepository.deleteExpired(Instant.now());
        verifyTokenRepository.deleteExpired(Instant.now());
    }

    /** 모든 기기에서 로그아웃: 리프레시 토큰을 지우고, 이미 발급된 액세스 토큰도 바로 받지 않게 한다. */
    private void endSessions(Long userId) {
        refreshTokenRepository.deleteByUserId(userId);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            jwtProvider.revokeAccessTokens(userId);
            return;
        }
        // 커밋 뒤에 끊는다: 먼저 끊으면 커밋 전까지 아직 살아 있는 리프레시 토큰으로 새 액세스 토큰을 받을 수 있다
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                jwtProvider.revokeAccessTokens(userId);
            }
        });
    }

    private void markVerified(User user) {
        if (user.getEmailVerifiedAt() == null) {
            user.setEmailVerifiedAt(LocalDateTime.now());
        }
        verifyTokenRepository.deleteByUserId(user.getId());
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private JavaMailSender mailSender() {
        return mailHost.isBlank() ? null : mailSender.getIfAvailable();
    }

    private User verified(Long userId, String password) {
        User user = userRepository.findById(userId).orElseThrow(() -> new AuthException("다시 로그인해 주세요."));
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw ApiException.badRequest("현재 비밀번호가 맞지 않습니다.");
        }
        return user;
    }

    /** 요청 스레드 밖에서 보낸다: SMTP 지연이 응답 시간으로 드러나면 가입 여부를 알 수 있다. */
    private void send(String what, String to, String subject, String text) {
        JavaMailSender sender = mailSender();
        if (sender == null) {
            log.warn("{} requested but mail is not configured (MAIL_HOST): nothing sent", what);
            return;
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(mailFrom);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        CompletableFuture.runAsync(() -> {
            try {
                sender.send(message);
            } catch (RuntimeException e) {
                log.error("{} mail failed", what, e);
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
