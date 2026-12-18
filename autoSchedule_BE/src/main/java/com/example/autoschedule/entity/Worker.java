package com.example.autoschedule.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** workers - 직원(FULL_TIME) / 알바생(PART_TIME) */
@Entity
@Table(name = "workers")
@Getter
@Setter
@NoArgsConstructor
public class Worker {

    public enum EmploymentType { FULL_TIME, PART_TIME }

    /** 급여 공제 방식. NONE 은 사장님이 아직 정하지 않았다는 뜻이다(공제 0). */
    public enum DeductionType { NONE, BUSINESS_3_3, INSURANCE_4 }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    @Column(nullable = false, length = 50)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "employment_type", nullable = false)
    private EmploymentType employmentType;

    @Column(length = 50)
    private String title;

    @Column(name = "hourly_wage", nullable = false)
    private Integer hourlyWage;

    @Column(length = 20)
    private String phone;

    /** 공제 방식. 컬럼은 varchar(20)(V9): MySQL 에서 @Enumerated 기본 매핑(ENUM)으로 검증되지 않도록 VARCHAR 로 고정한다 */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "deduction_type", nullable = false, length = 20)
    private DeductionType deductionType = DeductionType.NONE;

    /** 연소근로자(만 18세 미만) */
    @Column(name = "is_minor")
    private boolean minor = false;

    /** 직원용 주 소정근로시간 (예: 40) */
    @Column(name = "contract_weekly_hours")
    private Integer contractWeeklyHours;

    /** 알바생용 희망 최소 주간 시간 */
    @Column(name = "min_weekly_hours")
    private Integer minWeeklyHours;

    /** 알바생용 희망 최대 주간 시간 */
    @Column(name = "max_weekly_hours")
    private Integer maxWeeklyHours;

    /** 알바생 링크에서 쓰는 4자리 PIN 의 BCrypt 해시. null 이면 아직 정하지 않았다(처음 들어올 때 정한다). */
    @Column(name = "pin_hash", length = 72)
    private String pinHash;

    /** 알바생이 링크에서 가능 시간을 마지막으로 낸 시각. null 은 미제출 */
    @Column(name = "availability_submitted_at")
    private LocalDateTime availabilitySubmittedAt;

    /** 퇴사 처리한 날. null 이면 재직 중. 퇴사자는 지난 근무표 기록에만 남고 새 배치·알바생 링크에서는 빠진다. */
    @Column(name = "retired_at")
    private LocalDate retiredAt;

    @OneToMany(mappedBy = "worker", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<WorkerAvailability> availability = new ArrayList<>();

    /** 달별 가능 파트 표(알바생). 구성원을 지우면 함께 지워진다. */
    @OneToMany(mappedBy = "worker", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<WorkerMonthAvailability> monthAvailability = new ArrayList<>();

    /** 휴무 요청: 이 날짜에는 근무를 배치하지 않는다. */
    @ElementCollection
    @CollectionTable(name = "worker_days_off", joinColumns = @JoinColumn(name = "worker_id"))
    @Column(name = "day_off", nullable = false)
    private Set<LocalDate> daysOff = new HashSet<>();

    public boolean isFullTime() {
        return employmentType == EmploymentType.FULL_TIME;
    }
}