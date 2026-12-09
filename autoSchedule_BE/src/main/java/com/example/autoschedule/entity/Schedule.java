package com.example.autoschedule.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** schedules - 매장별 월간 근무표 */
@Entity
@Table(name = "schedules")
@Getter
@Setter
@NoArgsConstructor
public class Schedule {

    public enum Status { DRAFT, CONFIRMED }

    public enum GenerationType { MANUAL, AI, TEMPLATE }

    /** 주휴수당 정책: 최소화 / 허용 */
    public enum WeeklyHolidayPay { MINIMIZE, ALLOW }

    /** 우선순위: 공평 배분 / 인건비 절감 */
    public enum Priority { FAIRNESS, COST_SAVING }

    @Id
    @jakarta.persistence.GeneratedValue(strategy = jakarta.persistence.GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    /** 예: "2026-11" */
    @Column(name = "target_year_month", nullable = false, length = 7)
    private String targetYearMonth;

    @Enumerated(EnumType.STRING)
    private Status status = Status.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "generation_type", nullable = false)
    private GenerationType generationType;

    @Enumerated(EnumType.STRING)
    @Column(name = "weekly_holiday_pay")
    private WeeklyHolidayPay weeklyHolidayPay;

    @Enumerated(EnumType.STRING)
    private Priority priority;

    @Column(name = "ai_comment", columnDefinition = "TEXT")
    private String aiComment;

    /** 생성 방식 "RULE" | "AI". 예전 행은 null (generation_type 은 DB ENUM 이라 값을 늘릴 수 없어 따로 둔다) */
    @Column(name = "engine", length = 10)
    private String engine;

    /** 아래 세 합계는 {@code ReportService.refresh} 가 리포트와 같은 계산으로 채운 저장값이다(시간은 반올림한 정수). 화면 응답은 매번 새로 계산한 totals 를 쓴다. */
    @Column(name = "total_work_hours")
    private Integer totalWorkHours = 0;

    @Column(name = "expected_labor_cost")
    private Integer expectedLaborCost = 0;

    @Column(name = "holiday_pay_target_count")
    private Integer holidayPayTargetCount = 0;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private LocalDateTime updatedAt;

    /** 동시 수정 감지(낙관적 락). 기존 행은 DB 기본값 0 으로 채워진다. */
    @Version
    @ColumnDefault("0")
    @Column(nullable = false)
    private long version;

    @OneToMany(mappedBy = "schedule", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Shift> shifts = new ArrayList<>();

    /** 확정 뒤 수정 내역. 근무표를 지우면 근무처럼 cascade 로 함께 지워진다. */
    @OneToMany(mappedBy = "schedule", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ScheduleChange> changes = new ArrayList<>();

    public void addShift(Shift shift) {
        shift.setSchedule(this);
        shifts.add(shift);
    }
}