package com.example.autoschedule.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/** 출퇴근 기록. 알바생 쪽(ClockRequest, Mine)과 사장님 쪽(Row, Total, Month, SaveRequest). 시각은 "HH:mm" 이다. */
public class AttendanceDto {

    private static final String CLOCK = "^([01]\\d|2[0-3]):[0-5]\\d$";

    public record ClockRequest(@NotBlank @Size(max = 36) String shiftId) {}

    /** 알바생이 보는 자기 근무의 기록. 누르지 않은 시각은 null */
    public record Mine(String shiftId, String date, String clockIn, String clockOut) {}

    /**
     * 사장님이 보는 한 줄 = 계획된 근무 하나(기록이 없으면 id·clockIn·clockOut 이 null), 또는 근무표에 없는 기록(shiftId null).
     * status: BEFORE | WORKING | DONE | NO_SHOW | NO_CLOCK_OUT | ORPHAN. lateMinutes 는 지각이 아니면 0.
     * end 는 자정을 넘기면 "26:00" 표기(근무표와 같다). statusText 는 화면에 그대로 쓰는 글이다.
     */
    public record Row(Long id, String shiftId, Long staffId, String staffName, String date, String start, String end,
                      String clockIn, String clockOut, Integer workedMinutes, int lateMinutes, String status, String statusText,
                      boolean edited) {}

    public record Total(Long staffId, String staffName, int lateCount, int noShowCount, int workedMinutes) {}

    public record Month(String month, List<Row> rows, List<Total> totals) {}

    /** 사장님이 넣거나 고친다. 기록은 staffId + date + start(계획 시작)로 가리킨다. clockOut 은 비워도 된다 */
    public record SaveRequest(
            @NotNull Long staffId,
            @NotNull LocalDate date,
            @NotNull @Pattern(regexp = CLOCK, message = "시각은 HH:MM 으로 적어 주세요.") String start,
            @NotNull(message = "출근 시각을 넣어 주세요.") @Pattern(regexp = CLOCK, message = "시각은 HH:MM 으로 적어 주세요.") String clockIn,
            @Pattern(regexp = "^$|" + CLOCK, message = "시각은 HH:MM 으로 적어 주세요.") String clockOut) {}
}
