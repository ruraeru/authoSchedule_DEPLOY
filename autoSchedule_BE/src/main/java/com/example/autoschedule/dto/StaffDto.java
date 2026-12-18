package com.example.autoschedule.dto;

import com.example.autoschedule.entity.Worker.DeductionType;
import com.example.autoschedule.entity.Worker.EmploymentType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * 프론트(autoSchedule)의 Staff 형태 그대로 주고받는다. 요일 배열은 0=월 ... 6=일.
 * 알바생은 availableParts(요일별 가능 파트 id)·preferredWeeklyHours, 직원은 workHours(요일별 고정 근무)·contractWeeklyHours 를 쓴다.
 */
public class StaffDto {

    public record WorkTime(
            @NotNull @Pattern(regexp = StoreDto.START) String start,
            @NotNull @Pattern(regexp = StoreDto.END) String end) {}

    public record Request(
            @NotBlank @Size(max = 50) String name,
            @NotNull EmploymentType employmentType,
            @Size(max = 50) String title,
            @NotNull @Positive @Max(1_000_000) Integer hourlyWage,
            Boolean isMinor,
            @Min(0) @Max(168) Integer contractWeeklyHours,
            @Size(max = 2) List<@NotNull @Min(0) @Max(168) Integer> preferredWeeklyHours,
            @Size(max = 7) List<@Size(max = 20) List<@Size(max = 20) String>> availableParts,
            @Size(max = 7) List<@Valid WorkTime> workHours,
            @Size(max = 20) String phone,
            /** 휴무 요청 날짜(YYYY-MM-DD). 없으면 빈 목록 */
            @Size(max = 366) List<@Size(max = 10) String> daysOff,
            /** 달(YYYY-MM)별 가능 파트 표. 없으면(null) 저장된 달별 표를 그대로 둔다. 보내면 이 목록으로 통째로 바꾼다 */
            @Size(max = 120) Map<@Size(max = 7) String, @Size(max = 7) List<@Size(max = 20) List<@Size(max = 20) String>>> monthParts,
            /** 공제 방식. 없으면(null) 새 구성원은 NONE, 수정은 저장된 값을 그대로 둔다 */
            DeductionType deductionType) {}

    public record Response(
            Long id,
            String name,
            EmploymentType employmentType,
            String title,
            Integer hourlyWage,
            Boolean isMinor,
            Integer contractWeeklyHours,
            List<Integer> preferredWeeklyHours,
            List<List<String>> availableParts,
            List<WorkTime> workHours,
            String phone,
            List<String> daysOff,
            /** 알바생이 링크에서 PIN 을 정했는지 */
            boolean hasPin,
            /** 알바생이 링크에서 가능 시간을 마지막으로 낸 시각(ISO). 미제출이면 null */
            String availabilitySubmittedAt,
            /** 퇴사 처리한 날(YYYY-MM-DD). 재직 중이면 null */
            String retiredAt,
            /** 달(YYYY-MM)별 가능 파트 표. 그 달에는 availableParts 대신 이 표를 쓴다. 없으면 빈 객체 */
            Map<String, List<List<String>>> monthParts,
            DeductionType deductionType) {}
}
