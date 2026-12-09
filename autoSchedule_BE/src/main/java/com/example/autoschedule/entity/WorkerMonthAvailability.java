package com.example.autoschedule.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * worker_month_availability
 * 알바생이 특정 달(YYYY-MM)에만 쓰는 가능 파트 표. 그 달에는 기본 표(worker_availability) 대신 이 표만 본다.
 * (요일, part) 한 행이 가능한 칸 하나이고, 달마다 요일·part 가 모두 null 인 표식 행이 하나 있다:
 * 칸이 하나도 없거나 파트 삭제로 칸이 다 지워져도 "그 달 표가 있다"는 사실이 남아 기본 표로 돌아가지 않는다.
 */
@Entity
@Table(name = "worker_month_availability")
@Getter
@Setter
@NoArgsConstructor
public class WorkerMonthAvailability {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "worker_id", nullable = false)
    private Worker worker;

    /** YYYY-MM */
    @Column(name = "target_month", nullable = false, length = 7)
    private String targetMonth;

    @Enumerated(EnumType.STRING)
    @Column(name = "day_of_week")
    private Weekday dayOfWeek;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "part_id")
    private Part part;

    public WorkerMonthAvailability(Worker worker, String targetMonth, Weekday dayOfWeek, Part part) {
        this.worker = worker;
        this.targetMonth = targetMonth;
        this.dayOfWeek = dayOfWeek;
        this.part = part;
    }
}
