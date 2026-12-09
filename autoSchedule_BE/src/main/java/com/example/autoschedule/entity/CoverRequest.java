package com.example.autoschedule.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * cover_requests - 대타 요청. 알바생이 확정된 자기 근무 하나를 빼 달라고 내고, 사장님이 다른 사람에게 넘기거나 거절한다.
 * 근무는 사람·날짜·시각 스냅샷으로 가리키고 FK 가 없다. 그 근무가 사라지거나 달라지면 CLOSED 로 닫힌다(CoverRequestService).
 */
@Entity
@Table(name = "cover_requests")
@Getter
@Setter
@NoArgsConstructor
public class CoverRequest {

    public static final String OPEN = "OPEN";
    public static final String APPROVED = "APPROVED";
    public static final String DECLINED = "DECLINED";
    /** 알바생이 스스로 취소 */
    public static final String CANCELED = "CANCELED";
    /** 근무가 지워졌거나 사람·날짜·시각이 바뀌었거나 날짜가 지나 자동으로 닫힘 */
    public static final String CLOSED = "CLOSED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "store_id", nullable = false)
    private Long storeId;

    /** 요청한 사람 */
    @Column(name = "worker_id", nullable = false)
    private Long workerId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    /** 요청 당시 근무. 예: "1/5(화) 오픈 08:00–12:00" */
    @Column(name = "summary", nullable = false, length = 200)
    private String summary;

    @Column(name = "reason", length = 100)
    private String reason;

    /** OPEN | APPROVED | DECLINED | CANCELED | CLOSED. DB ENUM 은 값을 늘리기 어려워 문자열로 둔다 */
    @Column(name = "status", nullable = false, length = 10)
    private String status;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** OPEN 이 아닌 상태가 된 시각 */
    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    /** 승인과 취소가 동시에 들어오면 늦은 쪽이 409 로 실패하게 한다 */
    @Version
    @Column(nullable = false)
    private long version;
}
