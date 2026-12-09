package com.example.autoschedule.service;

import com.example.autoschedule.dto.StoreDto;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.User;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class StoreServiceRaceTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final UserRepository users = mock(UserRepository.class);
    final WorkerRepository workers = mock(WorkerRepository.class);
    final StoreService service = new StoreService(stores, new CurrentStore(stores), users,
            mock(WorkerAvailabilityRepository.class), workers, mock(ShiftRepository.class));

    private static HttpStatus status(Throwable t) {
        assertThat(t).isInstanceOf(ApiException.class);
        return ((ApiException) t).getStatus();
    }

    private static Store store(long id, String name) {
        Store s = new Store();
        s.setId(id);
        s.setName(name);
        return s;
    }

    /**
     * unique(user_id) 가 없어졌으므로 경쟁은 사용자 행 잠금이 막는다. 동시에 온 첫 요청 둘 다 "매장 없음"을 읽고,
     * 뒤에 잠금을 얻은 쪽은 잠금 읽기로 앞 요청의 매장을 발견한다: 매장을 또 만들지 않고 409 로 끝난다.
     */
    @Test
    void losingTheCreateRaceIsAConflictTheClientRetries() {
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.empty());
        when(stores.findFirstWithLockByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(new Store()));

        assertThat(status(catchThrowable(() -> service.ensureStore(1L)))).isEqualTo(HttpStatus.CONFLICT);
        assertThat(status(catchThrowable(() -> service.list(1L)))).isEqualTo(HttpStatus.CONFLICT);
        verify(stores, never()).saveAndFlush(any());
    }

    /** 잠금 → 잠금 읽기로 다시 확인 → 만들기 순서가 바뀌면 경쟁이 다시 열린다. */
    @Test
    void firstStoreIsCreatedOnlyAfterLockingTheOwnerAndRechecking() {
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.empty());
        when(stores.findFirstWithLockByUserIdOrderByIdAsc(1L)).thenReturn(Optional.empty());
        when(users.getReferenceById(1L)).thenReturn(new User());
        when(stores.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        Store created = service.ensureStore(1L);

        assertThat(created.getName()).isEqualTo("내 매장");
        assertThat(created.getParts()).hasSize(3);
        InOrder order = inOrder(users, stores);
        order.verify(users).findWithLockById(1L);
        order.verify(stores).findFirstWithLockByUserIdOrderByIdAsc(1L);
        order.verify(stores).saveAndFlush(any());
    }

    @Test
    void existingStoreIsReturnedWithoutCreating() {
        Store s = new Store();
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(s));
        assertThat(service.ensureStore(1L)).isSameAs(s);
        verify(stores, never()).saveAndFlush(any());
        verify(users, never()).findWithLockById(any());
    }

    @Test
    void listIsOldestFirstAndCreatesNothingWhenStoresExist() {
        when(stores.findByUserIdOrderByIdAsc(1L)).thenReturn(List.of(store(7, "본점"), store(8, "2호점")));
        assertThat(service.list(1L)).extracting(StoreDto.Summary::id, StoreDto.Summary::name)
                .containsExactly(tuple(7L, "본점"), tuple(8L, "2호점"));
        verify(stores, never()).saveAndFlush(any());
    }

    @Test
    void addCreatesAStoreWithTheDefaultsUnderTheOwnerLock() {
        when(stores.countByUserId(1L)).thenReturn(1L);
        when(users.getReferenceById(1L)).thenReturn(new User());
        when(stores.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        assertThat(service.add(1L, "2호점").name()).isEqualTo("2호점");

        ArgumentCaptor<Store> saved = ArgumentCaptor.forClass(Store.class);
        InOrder order = inOrder(users, stores);
        order.verify(users).findWithLockById(1L);
        order.verify(stores).countByUserId(1L);
        order.verify(stores).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getParts()).hasSize(3); // 새 계정의 기본 매장과 같은 설정
        assertThat(saved.getValue().getHours()).hasSize(7);
    }

    @Test
    void sixthStoreIsRefused() {
        when(stores.countByUserId(1L)).thenReturn((long) StoreService.MAX_STORES);
        Throwable t = catchThrowable(() -> service.add(1L, "6호점"));
        assertThat(status(t)).isEqualTo(HttpStatus.CONFLICT);
        assertThat(t).hasMessageContaining("최대 5개");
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
        StaffService staff = new StaffService(new CurrentStore(mock(StoreRepository.class)), workerRepo,
                mock(WorkerAvailabilityRepository.class), storeService, mock(ShiftRepository.class),
                mock(ScheduleRepository.class), mock(ReportService.class),
                mock(com.example.autoschedule.repository.ScheduleChangeRepository.class),
                mock(com.example.autoschedule.repository.CoverRequestRepository.class), mock(com.example.autoschedule.repository.AttendanceRepository.class));

        Throwable t = catchThrowable(() -> staff.create(1L, null));
        assertThat(t).isInstanceOf(ApiException.class);
        assertThat(((ApiException) t).getStatus()).isEqualTo(HttpStatus.CONFLICT);
    }
}
