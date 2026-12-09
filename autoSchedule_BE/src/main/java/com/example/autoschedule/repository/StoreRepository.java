package com.example.autoschedule.repository;

import com.example.autoschedule.entity.Store;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

/**
 * 한 사용자가 매장을 여러 개 가진다. "이 요청의 매장"은 service.CurrentStore 만 정한다:
 * 아래 user 조회를 다른 곳에서 "그 매장"을 고르는 데 쓰지 않는다.
 */
public interface StoreRepository extends JpaRepository<Store, Long> {

    /** 헤더가 없을 때의 매장: 가장 먼저 만든 것 (CurrentStore) */
    Optional<Store> findFirstByUserIdOrderByIdAsc(Long userId);

    /** 헤더로 고른 매장. 남의 매장 id 면 비어 있다 (CurrentStore, 매장 삭제) */
    Optional<Store> findByIdAndUserId(Long id, Long userId);

    /** 같은 달 DRAFT 교체(삭제 후 생성)를 매장 단위로 줄 세운다. 동시 요청이 DRAFT 를 두 개 만들지 않게 한다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Store> findFirstWithLockByUserIdOrderByIdAsc(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Store> findWithLockByIdAndUserId(Long id, Long userId);

    /** 매장 목록, 탈퇴(모든 매장 삭제) */
    List<Store> findByUserIdOrderByIdAsc(Long userId);

    long countByUserId(Long userId);

    /** 알바생 링크 */
    Optional<Store> findByShareCode(String shareCode);
}
