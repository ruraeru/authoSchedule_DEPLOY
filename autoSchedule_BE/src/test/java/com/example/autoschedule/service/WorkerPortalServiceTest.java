package com.example.autoschedule.service;

import com.example.autoschedule.auth.LoginThrottle;
import com.example.autoschedule.auth.jwt.JwtProvider;
import com.example.autoschedule.dto.WorkerPortalDto;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Worker;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.ScheduleRepository;
import com.example.autoschedule.repository.StoreRepository;
import com.example.autoschedule.repository.WorkerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkerPortalServiceTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final JwtProvider jwt = new JwtProvider("0123456789abcdef0123456789abcdef0123456789", 1800);
    final WorkerPortalService portal = new WorkerPortalService(stores, workers, mock(ScheduleRepository.class),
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
    void unknownLinkIsNotFound() {
        assertThat(status(catchThrowable(() -> portal.entry("nope")))).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
