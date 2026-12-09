package com.example.autoschedule.repository;

import com.example.autoschedule.entity.CoverRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CoverRequestRepository extends JpaRepository<CoverRequest, Long> {

    /** 매장의 열린 요청, 근무 날짜 순 */
    List<CoverRequest> findByStoreIdAndStatusOrderByWorkDateAscStartTimeAsc(Long storeId, String status);

    Optional<CoverRequest> findByIdAndStoreId(Long id, Long storeId);

    Optional<CoverRequest> findByIdAndWorkerId(Long id, Long workerId);

    /** 알바생 링크: 본인 요청(취소한 것 제외), 최신 먼저 */
    List<CoverRequest> findTop30ByWorkerIdAndStatusNotOrderByCreatedAtDescIdDesc(Long workerId, String status);

    long countByWorkerIdAndCreatedAtAfter(Long workerId, LocalDateTime since);

    /** 구성원을 지울 때 그 사람의 요청도 지운다. */
    @Modifying
    @Query("delete from CoverRequest c where c.workerId = :workerId")
    void deleteByWorkerId(@Param("workerId") Long workerId);

    /** 탈퇴할 때 매장의 요청을 지운다. */
    @Modifying
    @Query("delete from CoverRequest c where c.storeId = :storeId")
    void deleteByStoreId(@Param("storeId") Long storeId);
}
