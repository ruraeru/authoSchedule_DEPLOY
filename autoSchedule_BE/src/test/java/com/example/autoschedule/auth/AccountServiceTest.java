package com.example.autoschedule.auth;

import com.example.autoschedule.entity.User;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AccountServiceTest {

    final UserRepository users = mock(UserRepository.class);
    final RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
    final PasswordResetTokenRepository resetTokens = mock(PasswordResetTokenRepository.class);
    final StoreRepository stores = mock(StoreRepository.class);
    final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    @SuppressWarnings("unchecked")
    final ObjectProvider<JavaMailSender> mail = mock(ObjectProvider.class);
    final AccountService service = new AccountService(users, refreshTokens, resetTokens, mock(EmailVerificationTokenRepository.class), stores,
            mock(ScheduleRepository.class), mock(TemplateRepository.class), mock(WorkerRepository.class),
            mock(com.example.autoschedule.repository.CoverRequestRepository.class), mock(com.example.autoschedule.repository.AttendanceRepository.class), encoder,
            new LoginThrottle(), mail, "", "", "", "https://example.test");
    final User user = new User();

    @BeforeEach
    void setUp() {
        user.setId(1L);
        user.setEmail("a@example.com");
        user.setPasswordHash(encoder.encode("old-password"));
        when(users.findById(1L)).thenReturn(Optional.of(user));
        when(users.findByEmail("a@example.com")).thenReturn(Optional.of(user));
    }

    private static HttpStatus status(Throwable t) {
        assertThat(t).isInstanceOf(ApiException.class);
        return ((ApiException) t).getStatus();
    }

    @Test
    void changePasswordNeedsTheCurrentOneAndLogsOutEveryDevice() {
        assertThat(status(catchThrowable(() -> service.changePassword(1L, "wrong", "new-password"))))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        verify(refreshTokens, never()).deleteByUserId(any());

        service.changePassword(1L, "old-password", "new-password");
        assertThat(encoder.matches("new-password", user.getPasswordHash())).isTrue();
        verify(refreshTokens).deleteByUserId(1L);
    }

    @Test
    void deleteNeedsThePassword() {
        assertThat(status(catchThrowable(() -> service.delete(1L, "wrong")))).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(users, never()).delete(any());

        when(stores.findByUserId(1L)).thenReturn(Optional.empty());
        service.delete(1L, "old-password");
        verify(users).delete(user);
        verify(refreshTokens).deleteByUserId(1L);
    }

    @Test
    void resetStoresOnlyAHashAndTheTokenWorksOnce() {
        service.requestReset(" A@Example.com ");
        ArgumentCaptor<PasswordResetToken> saved = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(resetTokens).save(saved.capture());
        assertThat(saved.getValue().getTokenHash()).hasSize(64);
        assertThat(saved.getValue().getExpiresAt()).isAfter(Instant.now().plusSeconds(60 * 29));

        when(resetTokens.findByTokenHash(AccountService.hash("raw"))).thenReturn(
                Optional.of(new PasswordResetToken(1L, AccountService.hash("raw"), Instant.now().plusSeconds(60))));
        service.confirmReset("raw", "brand-new-pw");
        assertThat(encoder.matches("brand-new-pw", user.getPasswordHash())).isTrue();
        verify(resetTokens, times(2)).deleteByUserId(1L); // 요청 때 한 번, 사용 뒤 한 번
        verify(refreshTokens).deleteByUserId(1L);
    }

    @Test
    void unknownEmailIsSilentAndBadOrExpiredTokensAreRejected() {
        service.requestReset("nobody@example.com");
        verify(resetTokens, never()).save(any());

        assertThat(status(catchThrowable(() -> service.confirmReset("nope", "brand-new-pw")))).isEqualTo(HttpStatus.BAD_REQUEST);
        when(resetTokens.findByTokenHash(AccountService.hash("old"))).thenReturn(
                Optional.of(new PasswordResetToken(1L, AccountService.hash("old"), Instant.now().minusSeconds(1))));
        assertThat(status(catchThrowable(() -> service.confirmReset("old", "brand-new-pw")))).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(encoder.matches("old-password", user.getPasswordHash())).isTrue();
    }
}
