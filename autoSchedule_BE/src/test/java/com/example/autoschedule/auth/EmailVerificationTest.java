package com.example.autoschedule.auth;

import com.example.autoschedule.auth.jwt.JwtProvider;
import com.example.autoschedule.dto.UserDto;
import com.example.autoschedule.entity.User;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 이메일 인증: 가입 때 메일, 링크로 인증, 다시 보내기 제한, 재설정·탈퇴와의 관계. */
class EmailVerificationTest {

    final UserRepository users = mock(UserRepository.class);
    final RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
    final PasswordResetTokenRepository resetTokens = mock(PasswordResetTokenRepository.class);
    final EmailVerificationTokenRepository verifyTokens = mock(EmailVerificationTokenRepository.class);
    final StoreRepository stores = mock(StoreRepository.class);
    final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    final JavaMailSender sender = mock(JavaMailSender.class);
    final LoginThrottleTest.MutableClock clock = new LoginThrottleTest.MutableClock();
    final User user = new User();

    @BeforeEach
    void setUp() {
        user.setId(1L);
        user.setEmail("a@example.com");
        user.setPasswordHash(encoder.encode("old-password"));
        when(users.findById(1L)).thenReturn(Optional.of(user));
        when(users.saveAndFlush(any())).thenAnswer(call -> {
            User u = call.getArgument(0);
            u.setId(7L);
            return u;
        });
    }

    private AccountService account(String mailHost) {
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> mail = mock(ObjectProvider.class);
        when(mail.getIfAvailable()).thenReturn(sender);
        return new AccountService(users, refreshTokens, resetTokens, verifyTokens, stores,
                mock(ScheduleRepository.class), mock(TemplateRepository.class), mock(WorkerRepository.class),
                mock(CoverRequestRepository.class), mock(com.example.autoschedule.repository.AttendanceRepository.class), encoder, new LoginThrottle(clock), new com.example.autoschedule.auth.jwt.JwtProvider("0123456789abcdef0123456789abcdef0123456789", 1800), mail,
                mailHost, "", "from@example.test", "https://example.test");
    }

    private UserDto.Response signup(AccountService account) {
        JwtProvider jwt = mock(JwtProvider.class);
        AuthService auth = new AuthService(users, refreshTokens, jwt, encoder, 60, new LoginThrottle(), account);
        UserDto.SignupRequest req = new UserDto.SignupRequest();
        req.setName("사장님");
        req.setEmail("New@Example.com");
        req.setPassword("password1");
        req.setAgreed(true);
        return auth.signup(req).user();
    }

    private static HttpStatus status(Throwable t) {
        assertThat(t).isInstanceOf(ApiException.class);
        return ((ApiException) t).getStatus();
    }

    private EmailVerificationToken savedToken() {
        ArgumentCaptor<EmailVerificationToken> saved = ArgumentCaptor.forClass(EmailVerificationToken.class);
        verify(verifyTokens).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void signupWithMailLeavesTheUserUnverifiedAndMailsALinkWhoseHashIsStored() {
        assertThat(signup(account("smtp.example.test")).isEmailVerified()).isFalse();

        EmailVerificationToken token = savedToken();
        assertThat(token.getUserId()).isEqualTo(7L);
        assertThat(token.getExpiresAt()).isBetween(Instant.now().plus(Duration.ofHours(23)), Instant.now().plus(Duration.ofHours(24)));

        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender, timeout(5000)).send(mail.capture()); // 메일은 요청 스레드 밖에서 나간다
        assertThat(mail.getValue().getTo()).containsExactly("new@example.com");
        String text = mail.getValue().getText();
        String link = "https://example.test/verify-email?token=";
        assertThat(text).contains(link).contains("24시간").doesNotContain("new@example.com");
        String raw = text.substring(text.indexOf(link) + link.length()).split("\\s")[0];
        assertThat(raw).hasSize(43); // 32바이트, base64url
        assertThat(token.getTokenHash()).isEqualTo(AccountService.hash(raw)).isNotEqualTo(raw);
    }

    @Test
    void signupWithoutMailIsVerifiedAtOnceAndSendsNothing() {
        assertThat(signup(account("")).isEmailVerified()).isTrue();
        verify(verifyTokens, never()).save(any());
        verifyNoInteractions(sender);
    }

    @Test
    void mailFailureDoesNotFailSignup() {
        doThrow(new org.springframework.mail.MailSendException("down")).when(sender).send(any(SimpleMailMessage.class));
        assertThat(signup(account("smtp.example.test")).getEmail()).isEqualTo("new@example.com");
        verify(sender, timeout(5000)).send(any(SimpleMailMessage.class));
    }

    @Test
    void aValidTokenVerifiesOnceAndASecondUseIsRejected() {
        AccountService service = account("smtp.example.test");
        when(verifyTokens.findByTokenHash(AccountService.hash("raw")))
                .thenReturn(Optional.of(new EmailVerificationToken(1L, AccountService.hash("raw"), Instant.now().plusSeconds(60))))
                .thenReturn(Optional.empty()); // 쓰고 나면 행이 지워진다

        service.verifyEmail("raw");
        assertThat(user.getEmailVerifiedAt()).isNotNull();
        verify(verifyTokens).deleteByUserId(1L);

        assertThat(status(catchThrowable(() -> service.verifyEmail("raw")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(user.getEmailVerifiedAt()).isNotNull();
    }

    @Test
    void aDoubleSubmitOfTheSameTokenIsHarmless() throws Exception {
        AccountService service = account("smtp.example.test");
        // 두 요청이 모두 지우기 전의 토큰을 읽었다
        when(verifyTokens.findByTokenHash(AccountService.hash("raw")))
                .thenReturn(Optional.of(new EmailVerificationToken(1L, AccountService.hash("raw"), Instant.now().plusSeconds(60))));

        service.verifyEmail("raw");
        LocalDateTime first = user.getEmailVerifiedAt();
        service.verifyEmail("raw"); // 늦은 쪽: 오류 없이 끝나고 인증 시각은 그대로다
        assertThat(user.getEmailVerifiedAt()).isEqualTo(first);

        // 서비스는 토큰 엔티티를 지우지 않고 사용자 id 로 한 번에 지우는 문장만 부른다(0줄이어도 된다)
        verify(verifyTokens, times(2)).deleteByUserId(1L);
        verify(verifyTokens, never()).delete(any());
        verify(verifyTokens, never()).deleteAll(any());
        var m = EmailVerificationTokenRepository.class.getMethod("deleteByUserId", Long.class);
        assertThat(m.getAnnotation(org.springframework.data.jpa.repository.Query.class).value())
                .isEqualTo("delete from EmailVerificationToken t where t.userId = :userId");
        // 영속성 컨텍스트를 비우면 아직 flush 안 된 인증 시각이 버려진다
        assertThat(m.getAnnotation(org.springframework.data.jpa.repository.Modifying.class).clearAutomatically()).isFalse();
    }

    @Test
    void unknownAndExpiredTokensAreRejectedWithTheSameMessage() {
        AccountService service = account("smtp.example.test");
        when(verifyTokens.findByTokenHash(AccountService.hash("old"))).thenReturn(
                Optional.of(new EmailVerificationToken(1L, AccountService.hash("old"), Instant.now().minusSeconds(1))));

        Throwable unknown = catchThrowable(() -> service.verifyEmail("nope"));
        Throwable expired = catchThrowable(() -> service.verifyEmail("old"));
        assertThat(status(unknown)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(status(expired)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(expired).hasMessage(unknown.getMessage());
        assertThat(user.getEmailVerifiedAt()).isNull();
    }

    @Test
    void resendIsOncePerMinuteAndFivePerDay() {
        AccountService service = account("smtp.example.test");
        service.resendVerification(1L);
        assertThat(status(catchThrowable(() -> service.resendVerification(1L)))).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        for (int i = 0; i < 4; i++) {
            clock.now = clock.now.plus(Duration.ofMinutes(2));
            service.resendVerification(1L);
        }
        clock.now = clock.now.plus(Duration.ofMinutes(2));
        assertThat(status(catchThrowable(() -> service.resendVerification(1L)))).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        verify(verifyTokens, times(5)).save(any());

        clock.now = clock.now.plus(Duration.ofHours(24));
        service.resendVerification(1L);
        verify(verifyTokens, times(6)).save(any());
    }

    @Test
    void resendDoesNothingForAVerifiedUser() {
        AccountService service = account("smtp.example.test");
        user.setEmailVerifiedAt(LocalDateTime.now());
        service.resendVerification(1L);
        service.resendVerification(1L); // 제한에도 걸리지 않는다
        verify(verifyTokens, never()).save(any());
        verifyNoInteractions(sender);
    }

    @Test
    void finishingAPasswordResetAlsoVerifiesTheEmail() {
        AccountService service = account("smtp.example.test");
        when(resetTokens.findByTokenHash(AccountService.hash("raw"))).thenReturn(
                Optional.of(new PasswordResetToken(1L, AccountService.hash("raw"), Instant.now().plusSeconds(60))));
        service.confirmReset("raw", "brand-new-pw");
        assertThat(user.getEmailVerifiedAt()).isNotNull();
        verify(verifyTokens).deleteByUserId(1L);
    }

    @Test
    void aVerificationTokenIsNotAPasswordResetToken() {
        AccountService service = account("smtp.example.test");
        when(verifyTokens.findByTokenHash(AccountService.hash("raw"))).thenReturn(
                Optional.of(new EmailVerificationToken(1L, AccountService.hash("raw"), Instant.now().plusSeconds(60))));
        assertThat(status(catchThrowable(() -> service.confirmReset("raw", "brand-new-pw")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(encoder.matches("old-password", user.getPasswordHash())).isTrue();
    }

    @Test
    void deletingTheAccountRemovesItsVerificationTokens() {
        AccountService service = account("smtp.example.test");
        when(stores.findByUserIdOrderByIdAsc(1L)).thenReturn(java.util.List.of());
        service.delete(1L, "old-password");
        verify(verifyTokens).deleteByUserId(1L);
        verify(users).delete(user);
    }
}
