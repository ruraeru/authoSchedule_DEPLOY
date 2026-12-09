package com.example.autoschedule.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * attendance - 출퇴근 기록. 알바생이 링크에서 누른 시각이고 위치·기기 확인은 없다(사장님이 고칠 수 있다).
 * 근무는 사람·날짜·계획 시작 시각으로 가리키고(유니크) FK 가 없다. 근무표에서 그 근무가 사라져도 기록은 남는다(AttendanceService).
 */
@Entity
@Table(name = "attendance")
@Getter
@Setter
@NoArgsConstructor
public class Attendance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    @Column(name = "worker_id", nullable = false)
    private Long workerId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    /** 기록할 때의 계획 시각(스냅샷). 종료가 시작보다 이르거나 같으면 다음 날이다 */
    @Column(name = "planned_start", nullable = false)
    private LocalTime plannedStart;

    @Column(name = "planned_end", nullable = false)
    private LocalTime plannedEnd;

    @Column(name = "clock_in")
    private LocalDateTime clockIn;

    @Column(name = "clock_out")
    private LocalDateTime clockOut;

    /** 사장님이 시각을 넣거나 고친 기록 */
    @Column(name = "edited_by_owner", nullable = false)
    private boolean editedByOwner;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
