package com.example.autoschedule.service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * 법으로 정해지고 시행일에 따라 바뀌는 값. 계산 코드는 숫자를 직접 쓰지 않고 {@link #on}/{@link #forMonth} 로 찾는다.
 * 시간은 분 단위, 야간은 자정 기준 분이다.
 */
// shortcut: 코드에 둔 표다, 법이 바뀌면 여기에 시행일과 함께 한 줄 추가한다. 운영 중 수정이 필요해지면 DB 테이블로 옮긴다
public record LaborRules(LocalDate effectiveFrom, int minimumWage, int weeklyHolidayMinMinutes, double premiumRate,
                         int nightStartMin, int nightEndMin, int dailyRegularMin, int weeklyRegularMin,
                         int minorDailyMaxMin, int minorWeeklyMaxMin) {

    private static LaborRules of(LocalDate from, int minimumWage) {
        return new LaborRules(from, minimumWage, 15 * 60, 0.5, 22 * 60, 6 * 60, 8 * 60, 40 * 60, 7 * 60, 35 * 60);
    }

    /** 시행일 오름차순 */
    private static final List<LaborRules> TABLE = List.of(
            of(LocalDate.of(2026, 1, 1), 10_320),
            of(LocalDate.of(2027, 1, 1), 10_700));

    /** 그 날짜에 적용되는 값. 표의 첫 시행일보다 이른 날짜는 첫 줄을 쓴다. */
    public static LaborRules on(LocalDate date) {
        LaborRules found = TABLE.get(0);
        for (LaborRules r : TABLE) {
            if (!r.effectiveFrom.isAfter(date)) found = r;
        }
        return found;
    }

    /** 달의 1일 기준. 달 중간에 시행되는 변경은 다루지 않는다(법 개정은 보통 1월 1일 시행). */
    public static LaborRules forMonth(YearMonth month) {
        return on(month.atDay(1));
    }

    // ---------------------------------------------------------------- 4대보험 근로자 부담 요율 (연도별)

    /**
     * 그 해 4대보험 근로자 부담 요율. 요율은 백만분율(ppm, 1% = 10_000)로 두어 정수로 계산한다.
     * 장기요양은 건강보험료에 곱하는 비율이다.
     */
    public record InsuranceRates(int year, int nationalPensionPpm, int healthInsurancePpm,
                                 int longTermCareOfHealthPpm, int employmentInsurancePpm) {}

    /** 연도 오름차순 */
    private static final List<InsuranceRates> INSURANCE = List.of(
            new InsuranceRates(2026, 47_500, 35_950, 131_400, 9_000));

    /** 그 해 요율. 그 해가 표에 없으면 그 해 이전의 가장 최근 연도(그것도 없으면 첫 줄)를 쓴다. */
    public static InsuranceRates insuranceRates(int year) {
        InsuranceRates found = INSURANCE.get(0);
        for (InsuranceRates r : INSURANCE) {
            if (r.year() <= year) found = r;
        }
        return found;
    }
}
