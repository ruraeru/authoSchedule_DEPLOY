package com.example.autoschedule.service;

import com.example.autoschedule.auth.LoginThrottle;
import com.example.autoschedule.auth.jwt.JwtProvider;
import com.example.autoschedule.dto.WorkerPortalDto;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Worker;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.entity.ScheduleChange;
import com.example.autoschedule.repository.ScheduleChangeRepository;
import com.example.autoschedule.repository.ScheduleRepository;
import com.example.autoschedule.repository.StoreRepository;
import com.example.autoschedule.repository.WorkerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkerPortalServiceTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final ScheduleChangeRepository changes = mock(ScheduleChangeRepository.class);
    final JwtProvider jwt = new JwtProvider("0123456789abcdef0123456789abcdef0123456789", 1800);
    final WorkerPortalService portal = new WorkerPortalService(stores, workers, mock(ScheduleRepository.class),
            changes, mock(CoverRequestService.class), mock(AttendanceService.class),
            mock(StaffService.class), mock(StoreService.class), new BCryptPasswordEncoder(4), jwt, new LoginThrottle());
    final Worker worker = new Worker();

    @BeforeEach
    void setUp() {
        Store store = new Store();
        store.setId(1L);
        store.setName("매장");
        worker.setId(7L);
        worker.setName("이서준");
        worker.setStore(store);
        when(stores.findByShareCode("code")).thenReturn(Optional.of(store));
        when(workers.findByIdAndStoreId(7L, 1L)).thenReturn(Optional.of(worker));
    }

    private static HttpStatus status(Throwable t) {
        assertThat(t).isInstanceOf(ApiException.class);
        return ((ApiException) t).getStatus();
    }

    private WorkerPortalDto.Session login(String pin) {
        return portal.login("code", new WorkerPortalDto.LoginRequest(7L, pin), "1.1.1.1");
    }

    @Test
    void firstLoginSetsThePinAndLaterLoginsMustMatchIt() {
        String token = login("1234").token();
        assertThat(worker.getPinHash()).isNotNull();
        assertThat(portal.me("code", token).storeName()).isEqualTo("매장");
        assertThat(status(catchThrowable(() -> login("0000")))).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(login("1234").staffId()).isEqualTo(7L);
    }

    @Test
    void fiveWrongPinsLockTheWorkerEvenForTheRightPin() {
        login("1234");
        for (int i = 0; i < 5; i++) {
            catchThrowable(() -> login("0000"));
        }
        assertThat(status(catchThrowable(() -> login("1234")))).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void tokenStopsWorkingWhenThePinIsReset() {
        String token = login("1234").token();
        worker.setPinHash(null);
        assertThat(status(catchThrowable(() -> portal.me("code", token)))).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void ownerTokenAndWorkerTokenAreNotInterchangeable() {
        String workerToken = login("1234").token();
        assertThat(jwt.parseUserId(workerToken)).isEmpty();
        assertThat(status(catchThrowable(() -> portal.me("code", jwt.createAccessToken(7L)))))
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(status(catchThrowable(() -> portal.me("code", null)))).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void schedulesCarryOnlyTheLoggedInWorkersRecentChanges() {
        String token = login("1234").token();
        Worker other = new Worker();
        other.setId(8L);
        LocalDateTime at = LocalDateTime.of(2026, 11, 2, 9, 30);
        ScheduleChange mine = new ScheduleChange(null, worker, at, ScheduleChange.REMOVED, LocalDate.of(2026, 11, 3), "11/3(화) 마감 17:00–22:00");
        ScheduleChange theirs = new ScheduleChange(null, other, at, ScheduleChange.ADDED, LocalDate.of(2026, 11, 3), "11/3(화) 마감 17:00–22:00");
        when(changes.findTop30ByWorkerIdAndChangedAtAfterOrderByChangedAtDescIdDesc(eq(7L), any())).thenReturn(List.of(mine));
        when(changes.findTop30ByWorkerIdAndChangedAtAfterOrderByChangedAtDescIdDesc(eq(8L), any())).thenReturn(List.of(theirs));

        List<WorkerPortalDto.Change> got = portal.schedules("code", token).changes();

        assertThat(got).containsExactly(
                new WorkerPortalDto.Change("2026-11-02T09:30", ScheduleChange.REMOVED, "2026-11-03", "11/3(화) 마감 17:00–22:00"));
        verify(changes, never()).findTop30ByWorkerIdAndChangedAtAfterOrderByChangedAtDescIdDesc(eq(8L), any());
        verify(changes, never()).findAll();
        // 14일보다 오래된 것은 묻지 않는다
        verify(changes).findTop30ByWorkerIdAndChangedAtAfterOrderByChangedAtDescIdDesc(eq(7L),
                org.mockito.ArgumentMatchers.argThat(since -> since.isAfter(LocalDateTime.now().minusDays(15))
                        && since.isBefore(LocalDateTime.now().minusDays(13))));
    }

    @Test
    void monthTableWritesGoOnlyToTheWorkerInTheToken() {
        StaffService staff = mock(StaffService.class);
        WorkerPortalService p = new WorkerPortalService(stores, workers, mock(ScheduleRepository.class), changes,
                mock(CoverRequestService.class), mock(AttendanceService.class), staff, mock(StoreService.class), new BCryptPasswordEncoder(4), jwt,
                new LoginThrottle());
        Worker other = new Worker();
        other.setId(8L);
        other.setStore(worker.getStore());
        other.setPinHash(new BCryptPasswordEncoder(4).encode("9999"));
        when(workers.findByIdAndStoreId(8L, 1L)).thenReturn(Optional.of(other));
        String token = p.login("code", new WorkerPortalDto.LoginRequest(7L, "1234"), "1.1.1.1").token();
        List<List<String>> table = List.of(List.of("10"));

        // 요청에는 구성원 id 가 없다: 누구 표인지는 토큰만 정한다
        p.submit("code", token, new WorkerPortalDto.AvailabilityRequest("2027-01", table, List.of()));
        p.removeMonth("code", token, "2027-01");
        verify(staff).submitAvailability(worker, "2027-01", table, List.of());
        verify(staff).removeMonth(worker, "2027-01");

        // 토큰이 없거나, 사장님 토큰이거나, 남의 PIN 으로 만든 토큰이면 아무것도 쓰지 않는다
        for (String bad : new String[]{null, "x", jwt.createAccessToken(8L), jwt.createWorkerToken(8L, "wrongpin")}) {
            assertThat(status(catchThrowable(() -> p.submit("code", bad,
                    new WorkerPortalDto.AvailabilityRequest("2027-01", table, List.of()))))).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(status(catchThrowable(() -> p.removeMonth("code", bad, "2027-01")))).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        verify(staff, never()).submitAvailability(eq(other), any(), any(), any());
        verify(staff, never()).removeMonth(eq(other), any());
    }

    @Test
    void unknownLinkIsNotFound() {
        assertThat(status(catchThrowable(() -> portal.entry("nope")))).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
