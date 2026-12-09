package com.example.autoschedule.repository;

import com.example.autoschedule.entity.ScheduleChange;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface ScheduleChangeRepository extends JpaRepository<ScheduleChange, Long> {

    /** 알바생 링크: 본인의 최근 변경, 최신 먼저 */
    List<ScheduleChange> findTop30ByWorkerIdAndChangedAtAfterOrderByChangedAtDescIdDesc(Long workerId, LocalDateTime since);

    /** 구성원을 지우기 전에 그 사람의 변경 내역을 지운다(FK 에 ON DELETE 가 없다). */
    @Modifying
    @Query("delete from ScheduleChange c where c.worker.id = :workerId")
    void deleteByWorkerId(@Param("workerId") Long workerId);
}
