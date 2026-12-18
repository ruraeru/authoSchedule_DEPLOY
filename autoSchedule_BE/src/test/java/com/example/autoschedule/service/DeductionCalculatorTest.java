package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleReportDto.Deductions;
import com.example.autoschedule.entity.Worker.DeductionType;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;

/** 공제: 3.3%, 4대보험(근로자 부담), 없음. 항목마다 10원 미만 절사 */
class DeductionCalculatorTest {

    static final YearMonth DEC = YearMonth.of(2026, 12);

    @Test
    void businessIncomeIsThreePercentPlusTenPercentLocalTaxEachFlooredToTenWon() {
        Deductions d = DeductionCalculator.calculate(DeductionType.BUSINESS_3_3, 1_234_567, DEC);
        assertThat(d.getIncomeTax()).isEqualTo(37_030);      // 37,037.01
        assertThat(d.getLocalIncomeTax()).isEqualTo(3_700);  // 절사한 소득세 37,030 × 10% = 3,703
        assertThat(d.getNationalPension() + d.getHealthInsurance() + d.getLongTermCare() + d.getEmploymentInsurance()).isZero();
        assertThat(d.getTotal()).isEqualTo(40_730);
    }

    @Test
    void fourInsurancesUse2026EmployeeRatesAndCareIsOnTheFlooredHealthPremium() {
        Deductions d = DeductionCalculator.calculate(DeductionType.INSURANCE_4, 1_234_567, DEC);
        assertThat(d.getNationalPension()).isEqualTo(58_640);     // 4.75%  = 58,641.93
        assertThat(d.getHealthInsurance()).isEqualTo(44_380);     // 3.595% = 44,382.68
        assertThat(d.getLongTermCare()).isEqualTo(5_830);         // 44,380 × 13.14% = 5,831.53
        assertThat(d.getEmploymentInsurance()).isEqualTo(11_110); // 0.9%   = 11,111.10
        assertThat(d.getIncomeTax()).isZero();                    // 간이세액은 계산하지 않는다
        assertThat(d.getLocalIncomeTax()).isZero();
        assertThat(d.getTotal()).isEqualTo(58_640 + 44_380 + 5_830 + 11_110);
    }

    @Test
    void noneDeductsNothing() {
        Deductions d = DeductionCalculator.calculate(DeductionType.NONE, 1_234_567, DEC);
        assertThat(d.getTotal()).isZero();
        assertThat(d.getIncomeTax()).isZero();
        assertThat(d.getHealthInsurance()).isZero();
    }

    @Test
    void smallAmountsFloorToZeroAndAYearMissingFromTheTableUsesTheLatestYear() {
        assertThat(DeductionCalculator.calculate(DeductionType.BUSINESS_3_3, 300, DEC).getTotal()).isZero(); // 9원 → 0
        assertThat(LaborRules.insuranceRates(2031).year()).isEqualTo(2026);
        assertThat(DeductionCalculator.calculate(DeductionType.INSURANCE_4, 1_234_567, YearMonth.of(2031, 1)).getTotal())
                .isEqualTo(DeductionCalculator.calculate(DeductionType.INSURANCE_4, 1_234_567, DEC).getTotal());
    }
}
