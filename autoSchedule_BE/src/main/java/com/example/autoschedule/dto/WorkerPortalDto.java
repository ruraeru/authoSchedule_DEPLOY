package com.example.autoschedule.dto;

import com.example.autoschedule.entity.Worker.DeductionType;
import com.example.autoschedule.entity.Worker.EmploymentType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/** 알바생 링크(/s/{코드}) 화면이 주고받는 형태. 시급·전화번호 같은 남의 정보는 담지 않는다. */
public class WorkerPortalDto {

    public record Name(Long id, String name, boolean hasPin) {}

    /** 링크 첫 화면: 이름을 고른다 */
    public record Entry(String storeName, List<Name> staff) {}

    public record LoginRequest(
            @NotNull Long staffId,
            @NotNull @Pattern(regexp = "^\\d{4}$", message = "PIN은 숫자 4자리입니다.") String pin) {}

    public record Session(String token, Long staffId, String name) {}

    /** 알바생 본인에게 돌려주는 자기 정보: 가능 시간 화면이 쓰는 것만. 시급·전화번호·계약 시간 등은 본인에게도 내려주지 않는다 */
    public record MyStaff(Long id, String name, EmploymentType employmentType, List<List<String>> availableParts,
                          Map<String, List<List<String>>> monthParts, List<String> daysOff, String availabilitySubmittedAt) {
        public static MyStaff from(StaffDto.Response s) {
            return new MyStaff(s.id(), s.name(), s.employmentType(), s.availableParts(), s.monthParts(), s.daysOff(),
                    s.availabilitySubmittedAt());
        }
    }

    public record Me(String storeName, MyStaff staff, List<StoreDto.PartItem> parts) {}

    /** month(YYYY-MM)가 있으면 availableParts 는 그 달만의 표다. 없으면 기본 표 */
    public record AvailabilityRequest(
            @Size(max = 7) String month,
            @Size(max = 7) List<@Size(max = 20) List<@Size(max = 20) String>> availableParts,
            @Size(max = 100) List<@Size(max = 10) String> daysOff) {}

    /** 확정된 근무표 한 달 */
    public record Month(Long id, String yearMonth, List<ScheduleDto.ShiftBody> shifts) {}

    /** 확정 뒤 바뀐 내 근무 한 줄. kind: ADDED | REMOVED | CHANGED */
    public record Change(String changedAt, String kind, String date, String summary) {}

    /** changes·coverRequests 는 본인 것만(최근 14일, 최신 먼저. 열린 대타 요청은 기간과 상관없이). attendance 는 오늘(과 지금 누를 수 있는 어제·내일) 내 근무의 출퇴근 기록 */
    public record Schedules(List<Name> staff, List<StoreDto.PartItem> parts, List<Month> months, List<Change> changes,
                            List<CoverRequestDto.Mine> coverRequests, List<AttendanceDto.Mine> attendance) {}

    /** 급여 명세서가 있는 달(YYYY-MM): 본인 근무가 있는 확정 근무표의 달, 최신 먼저 */
    public record PayslipMonths(List<String> months) {}

    /** 본인 급여 명세서. 숫자는 그 달 확정 근무표 리포트의 본인 행 그대로다(예상 금액) */
    public record Payslip(String month, String storeName, String branch, String name, int hourlyWage, int workDays,
                          double workHours, double overtimeHours, double nightHours, long basePay, long weeklyHolidayPay,
                          long overtimePremium, long nightPremium, long totalPay, DeductionType deductionType,
                          ScheduleReportDto.Deductions deductions, long netPay, List<String> notes) {}
}
