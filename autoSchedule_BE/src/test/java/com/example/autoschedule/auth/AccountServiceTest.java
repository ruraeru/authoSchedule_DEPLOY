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
    final ScheduleRepository schedules = mock(ScheduleRepository.class);
    final TemplateRepository templates = mock(TemplateRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final com.example.autoschedule.repository.CoverRequestRepository coverRequests = mock(com.example.autoschedule.repository.CoverRequestRepository.class);
    final com.example.autoschedule.repository.AttendanceRepository attendance = mock(com.example.autoschedule.repository.AttendanceRepository.class);
    final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    @SuppressWarnings("unchecked")
    final ObjectProvider<JavaMailSender> mail = mock(ObjectProvider.class);
    final com.example.autoschedule.auth.jwt.JwtProvider jwt = new com.example.autoschedule.auth.jwt.JwtProvider("0123456789abcdef0123456789abcdef0123456789", 1800);
    final AccountService service = new AccountService(users, refreshTokens, resetTokens, mock(EmailVerificationTokenRepository.class), stores,
            schedules, templates, workers, coverRequests, attendance, encoder,
            new LoginThrottle(), jwt, mail, "", "", "", "https://example.test");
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

        when(stores.findByUserIdOrderByIdAsc(1L)).thenReturn(java.util.List.of());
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

    // ---- 매장 여러 개 ----

    private static com.example.autoschedule.entity.Store store(long id) {
        com.example.autoschedule.entity.Store s = new com.example.autoschedule.entity.Store();
        s.setId(id);
        return s;
    }

    @Test
    void deletingTheAccountRemovesEveryStore() {
        var a = store(7);
        var b = store(8);
        when(stores.findByUserIdOrderByIdAsc(1L)).thenReturn(java.util.List.of(a, b));

        service.delete(1L, "old-password");

        for (var s : java.util.List.of(a, b)) {
            verify(attendance).deleteByStoreId(s.getId());
            verify(coverRequests).deleteByStoreId(s.getId());
            verify(workers).findByStoreIdOrderById(s.getId());
            verify(stores).delete(s);
        }
        verify(users).delete(user);
    }

    @Test
    void deletingTheAccountLocksTheUserRowBeforeAnythingElse() {
        var a = store(7);
        when(stores.findByUserIdOrderByIdAsc(1L)).thenReturn(java.util.List.of(a));

        service.delete(1L, "old-password");

        // 매장 추가·삭제와 같은 순서: 사용자 행 잠금 → 비밀번호 확인 → 매장 → 사용자
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(users, stores);
        order.verify(users).findWithLockById(1L);
        order.verify(users).findById(1L);
        order.verify(stores).findByUserIdOrderByIdAsc(1L);
        order.verify(stores).delete(a);
        order.verify(users).delete(user);

        // 비밀번호가 틀려도 잠금이 먼저이고, 아무것도 지우지 않는다
        org.mockito.Mockito.clearInvocations(users, stores);
        assertThat(status(catchThrowable(() -> service.delete(1L, "wrong")))).isEqualTo(HttpStatus.BAD_REQUEST);
        org.mockito.InOrder again = org.mockito.Mockito.inOrder(users);
        again.verify(users).findWithLockById(1L);
        again.verify(users).findById(1L);
        verify(stores, never()).findByUserIdOrderByIdAsc(any());
        verify(users, never()).delete(any());
    }

    @Test
    void deletingAStoreRemovesOnlyThatStoreAndKeepsTheAccount() {
        var b = store(8);
        when(stores.findWithLockByIdAndUserId(8L, 1L)).thenReturn(Optional.of(b));
        when(stores.countByUserId(1L)).thenReturn(2L);

        service.deleteStore(1L, 8L, "old-password");

        // 탈퇴와 같은 정리 순서(purge)를 탄다
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(users, coverRequests, attendance, schedules, templates, workers, stores);
        order.verify(users).findWithLockById(1L);
        order.verify(coverRequests).deleteByStoreId(8L);
        order.verify(attendance).deleteByStoreId(8L);
        order.verify(schedules).findByStoreIdOrderByTargetYearMonthDesc(8L);
        order.verify(templates).findByStoreIdOrderByCreatedAtDesc(8L);
        order.verify(workers).findByStoreIdOrderById(8L);
        order.verify(stores).delete(b);
        // 다른 매장(7)과 계정은 건드리지 않는다
        verify(attendance, never()).deleteByStoreId(7L);
        verify(coverRequests, never()).deleteByStoreId(7L);
        verify(workers, never()).findByStoreIdOrderById(7L);
        verify(stores, org.mockito.Mockito.times(1)).delete(any(com.example.autoschedule.entity.Store.class));
        verify(users, never()).delete(any());
        verify(refreshTokens, never()).deleteByUserId(any());
    }

    @Test
    void theLastStoreCannotBeDeleted() {
        when(stores.findWithLockByIdAndUserId(7L, 1L)).thenReturn(Optional.of(store(7)));
        when(stores.countByUserId(1L)).thenReturn(1L);
        assertThat(status(catchThrowable(() -> service.deleteStore(1L, 7L, "old-password")))).isEqualTo(HttpStatus.CONFLICT);
        verify(stores, never()).delete(any(com.example.autoschedule.entity.Store.class));
        verify(attendance, never()).deleteByStoreId(any());
    }

    @Test
    void deletingAStoreNeedsThePasswordAndOwnership() {
        when(stores.findWithLockByIdAndUserId(8L, 1L)).thenReturn(Optional.of(store(8)));
        when(stores.countByUserId(1L)).thenReturn(2L);
        assertThat(status(catchThrowable(() -> service.deleteStore(1L, 8L, "wrong")))).isEqualTo(HttpStatus.BAD_REQUEST);
        // 9 는 남의 매장: (9, 1) 조회가 비어 있다
        assertThat(status(catchThrowable(() -> service.deleteStore(1L, 9L, "old-password")))).isEqualTo(HttpStatus.NOT_FOUND);
        verify(stores, never()).delete(any(com.example.autoschedule.entity.Store.class));
        verify(attendance, never()).deleteByStoreId(any());
    }

    @Test
    void changingThePasswordEndsAccessTokensAlreadyIssuedButNotTheNextLogin() {
        String other = jwt.createAccessToken(1L);
        String someoneElse = jwt.createAccessToken(2L);

        service.changePassword(1L, "old-password", "new-password");

        assertThat(jwt.parseUserId(other)).isEmpty();
        assertThat(jwt.parseUserId(someoneElse)).contains(2L);
        // 같은 초(같은 ms)에 다시 로그인해도 새 토큰은 통한다
        assertThat(jwt.parseUserId(jwt.createAccessToken(1L))).contains(1L);
    }

    @Test
    void finishingAResetAndDeletingTheAccountEndAccessTokensToo() {
        String before = jwt.createAccessToken(1L);
        when(resetTokens.findByTokenHash(any())).thenReturn(
                Optional.of(new PasswordResetToken(1L, "h", Instant.now().plusSeconds(60))));
        service.confirmReset("t", "new-password");
        assertThat(jwt.parseUserId(before)).isEmpty();

        String afterReset = jwt.createAccessToken(1L);
        assertThat(jwt.parseUserId(afterReset)).contains(1L);
        when(stores.findByUserIdOrderByIdAsc(1L)).thenReturn(java.util.List.of());
        service.delete(1L, "new-password");
        assertThat(jwt.parseUserId(afterReset)).isEmpty();
    }
}
