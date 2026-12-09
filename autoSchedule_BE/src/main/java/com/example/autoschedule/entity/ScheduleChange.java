package com.example.autoschedule.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** schedule_changes - 확정된 근무표를 고쳐 저장했을 때 그 사람에게 보여줄 변경 한 줄 */
@Entity
@Table(name = "schedule_changes")
@Getter
@Setter
@NoArgsConstructor
public class ScheduleChange {

    public static final String ADDED = "ADDED";
    public static final String REMOVED = "REMOVED";
    public static final String CHANGED = "CHANGED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "schedule_id", nullable = false)
    private Schedule schedule;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "worker_id", nullable = false)
    private Worker worker;

    @Column(name = "changed_at", nullable = false)
    private LocalDateTime changedAt;

    /** ADDED | REMOVED | CHANGED. DB ENUM 은 값을 늘리기 어려워 문자열로 둔다(schedules.engine 과 같음) */
    @Column(name = "kind", nullable = false, length = 10)
    private String kind;

    /** 바뀐 근무의 날짜(CHANGED 는 바뀐 뒤 날짜) */
    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    /** 예: "1/5(화) 오픈 08:00–12:00 → 마감 17:00–22:00" */
    @Column(name = "summary", nullable = false, length = 200)
    private String summary;

    public ScheduleChange(Schedule schedule, Worker worker, LocalDateTime changedAt, String kind, LocalDate workDate, String summary) {
        this.schedule = schedule;
        this.worker = worker;
        this.changedAt = changedAt;
        this.kind = kind;
        this.workDate = workDate;
        this.summary = summary;
    }
}
