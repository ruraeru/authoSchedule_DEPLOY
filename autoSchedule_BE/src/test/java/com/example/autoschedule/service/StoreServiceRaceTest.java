package com.example.autoschedule.service;

import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.User;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class StoreServiceRaceTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final StoreService service = new StoreService(stores, users, mock(WorkerAvailabilityRepository.class), workers,
            mock(ShiftRepository.class));

    @Test
    void losingTheCreateRaceIsAConflictTheClientRetries() {
        when(stores.findByUserId(1L)).thenReturn(Optional.empty());
        when(users.getReferenceById(1L)).thenReturn(new User());
        when(stores.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_stores_user"));

        Throwable t = catchThrowable(() -> service.ensureStore(1L));
        assertThat(t).isInstanceOf(ApiException.class);
        assertThat(((ApiException) t).getStatus()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void existingStoreIsReturnedWithoutCreating() {
        Store s = new Store();
        when(stores.findByUserId(1L)).thenReturn(Optional.of(s));
        assertThat(service.ensureStore(1L)).isSameAs(s);
        verify(stores, never()).saveAndFlush(any());
    }

    @Test
    void staffCapIs100() {
        Store store = new Store();
        store.setId(9L);
        StoreService storeService = mock(StoreService.class);
        WorkerRepository workerRepo = mock(WorkerRepository.class);
        when(storeService.ensureStore(1L)).thenReturn(store);
        when(workerRepo.countByStoreId(9L)).thenReturn(100L);
        StaffService staff = new StaffService(mock(StoreRepository.class), workerRepo,
                mock(WorkerAvailabilityRepository.class), storeService, mock(ShiftRepository.class),
                mock(ScheduleRepository.class), mock(ReportService.class),
                mock(com.example.autoschedule.repository.ScheduleChangeRepository.class),
                mock(com.example.autoschedule.repository.CoverRequestRepository.class), mock(com.example.autoschedule.repository.AttendanceRepository.class));

        Throwable t = catchThrowable(() -> staff.create(1L, null));
        assertThat(t).isInstanceOf(ApiException.class);
        assertThat(((ApiException) t).getStatus()).isEqualTo(HttpStatus.CONFLICT);
    }
}
