package com.example.autoschedule.service;

import com.example.autoschedule.entity.Store;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.StoreRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 사용자 1 의 매장은 7(먼저 만든 것)과 8, 매장 9 는 사용자 2 의 것이다. */
class CurrentStoreTest {

    final StoreRepository stores = mock(StoreRepository.class);
    final CurrentStore current = new CurrentStore(stores);
    final Store oldest = store(7L);
    final Store second = store(8L);

    CurrentStoreTest() {
        when(stores.findFirstByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(oldest));
        when(stores.findFirstWithLockByUserIdOrderByIdAsc(1L)).thenReturn(Optional.of(oldest));
        when(stores.findByIdAndUserId(7L, 1L)).thenReturn(Optional.of(oldest));
        when(stores.findByIdAndUserId(8L, 1L)).thenReturn(Optional.of(second));
        when(stores.findWithLockByIdAndUserId(8L, 1L)).thenReturn(Optional.of(second));
        // 9 는 남의 매장: (9, 1) 조회는 비어 있다(mock 기본값)
    }

    static Store store(Long id) {
        Store s = new Store();
        s.setId(id);
        return s;
    }

    /** 다른 테스트 클래스도 쓴다: 요청에 X-Store-Id 를 싣는다(null 이면 헤더 없는 요청). */
    static void header(String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (value != null) request.addHeader(CurrentStore.HEADER, value);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static HttpStatus status(Throwable t) {
        assertThat(t).isInstanceOf(ApiException.class);
        return ((ApiException) t).getStatus();
    }

    @Test
    void withoutHeaderItIsTheOldestStore() {
        assertThat(current.find(1L)).containsSame(oldest); // 요청 밖(스케줄러, 테스트)
        header(null);
        assertThat(current.find(1L)).containsSame(oldest);
        assertThat(current.findLocked(1L)).containsSame(oldest);
        verify(stores, never()).findByIdAndUserId(anyLong(), anyLong());
    }

    @Test
    void findLockedOutsideARequestFailsInsteadOfPickingTheFirstStore() {
        // 요청 밖(다른 스레드, 스케줄러): 헤더를 읽을 수 없으니 쓰기용 조회는 멈춘다. 읽기용 find 는 예전 그대로다
        assertThat(catchThrowable(() -> current.findLocked(1L))).isInstanceOf(IllegalStateException.class);
        verify(stores, never()).findFirstWithLockByUserIdOrderByIdAsc(any());
        assertThat(current.find(1L)).containsSame(oldest);
    }

    @Test
    void withoutHeaderANewUserHasNoStoreYet() {
        header(null);
        assertThat(current.find(3L)).isEmpty();
    }

    @Test
    void headerOfMyStorePicksThatStore() {
        header("8");
        assertThat(current.find(1L)).containsSame(second);
        assertThat(current.findLocked(1L)).containsSame(second);
        verify(stores, never()).findFirstByUserIdOrderByIdAsc(any());
        verify(stores, never()).findFirstWithLockByUserIdOrderByIdAsc(any());
    }

    @Test
    void headerOfSomeoneElsesStoreIs404AndNeverFallsBack() {
        header("9");
        Throwable t = catchThrowable(() -> current.find(1L));
        assertThat(status(t)).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(t).hasMessage(CurrentStore.NOT_FOUND);
        assertThat(status(catchThrowable(() -> current.findLocked(1L)))).isEqualTo(HttpStatus.NOT_FOUND);
        verify(stores, never()).findFirstByUserIdOrderByIdAsc(any());
        verify(stores, never()).findFirstWithLockByUserIdOrderByIdAsc(any());
    }

    @Test
    void unknownIdIs404() {
        header("12345");
        assertThat(status(catchThrowable(() -> current.find(1L)))).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void garbageIs400() {
        for (String bad : new String[]{"abc", "", "7,8", "7 or 1=1", "1e3"}) {
            header(bad);
            assertThat(status(catchThrowable(() -> current.find(1L)))).as(bad).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(status(catchThrowable(() -> current.findLocked(1L)))).as(bad).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        verify(stores, never()).findFirstByUserIdOrderByIdAsc(any());
    }
}
