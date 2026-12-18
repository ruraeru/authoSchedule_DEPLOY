package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleReportDto;
import com.example.autoschedule.entity.Worker.DeductionType;

import java.time.YearMonth;

/**
 * 급여 공제액. 과세 대상은 그 달 totalPay 전부(비과세 구분 없음)이고, 항목마다 10원 미만을 버린다.
 * 서버에서만 계산한다(프론트는 계산하지 않는다).
 */
// shortcut: 근로소득세(간이세액표)는 0, 국민연금 기준소득월액 상·하한과 60세 이상·월 60시간 미만 제외는 반영하지 않는다. 실제 급여 신고용으로 쓰게 되면 넣는다
public final class DeductionCalculator {

    private static final long PPM = 1_000_000;
    /** 사업소득 원천징수 3%, 지방소득세는 소득세의 10% */
    private static final long BUSINESS_INCOME_TAX_PPM = 30_000;
    private static final long LOCAL_INCOME_TAX_PPM = 100_000;

    private DeductionCalculator() {}

    public static ScheduleReportDto.Deductions calculate(DeductionType type, long totalPay, YearMonth month) {
        long incomeTax = 0, localIncomeTax = 0, pension = 0, health = 0, care = 0, employment = 0;
        if (type == DeductionType.BUSINESS_3_3) {
            incomeTax = part(totalPay, BUSINESS_INCOME_TAX_PPM);
            localIncomeTax = part(incomeTax, LOCAL_INCOME_TAX_PPM);
        } else if (type == DeductionType.INSURANCE_4) {
            LaborRules.InsuranceRates r = LaborRules.insuranceRates(month.getYear());
            pension = part(totalPay, r.nationalPensionPpm());
            health = part(totalPay, r.healthInsurancePpm());
            care = part(health, r.longTermCareOfHealthPpm());
            employment = part(totalPay, r.employmentInsurancePpm());
        }
        return ScheduleReportDto.Deductions.builder()
                .incomeTax(incomeTax).localIncomeTax(localIncomeTax).nationalPension(pension)
                .healthInsurance(health).longTermCare(care).employmentInsurance(employment)
                .total(incomeTax + localIncomeTax + pension + health + care + employment).build();
    }

    /** amount × ppm / 1,000,000 을 10원 단위로 내림 */
    private static long part(long amount, long ppm) {
        return amount * ppm / PPM / 10 * 10;
    }
}
