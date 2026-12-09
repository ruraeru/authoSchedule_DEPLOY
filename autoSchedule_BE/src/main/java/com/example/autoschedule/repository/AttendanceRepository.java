package com.example.autoschedule.repository;

import com.example.autoschedule.entity.Attendance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface AttendanceRepository extends JpaRepository<Attendance, Long> {

    /** 한 근무의 기록(유니크 키) */
    Optional<Attendance> findByWorkerIdAndWorkDateAndPlannedStart(Long workerId, LocalDate workDate, LocalTime plannedStart);

    List<Attendance> findByWorkerIdAndWorkDateBetween(Long workerId, LocalDate from, LocalDate to);

    List<Attendance> findByStoreIdAndWorkDateBetween(Long storeId, LocalDate from, LocalDate to);

    Optional<Attendance> findByIdAndStoreId(Long id, Long storeId);

    /** 구성원을 지울 때 그 사람의 기록도 지운다(퇴사 처리는 남긴다). */
    @Modifying
    @Query("delete from Attendance a where a.workerId = :workerId")
    void deleteByWorkerId(@Param("workerId") Long workerId);

    /** 탈퇴할 때 매장의 기록을 지운다. */
    @Modifying
    @Query("delete from Attendance a where a.storeId = :storeId")
    void deleteByStoreId(@Param("storeId") Long storeId);
}
