// 급여 내보내기: 서버가 계산한 report 숫자를 표와 CSV 모양으로 옮기기만 한다. 금액 계산은 하지 않는다
import type { ReportWorker, ScheduleReport } from '../types';
import { csv, csvFileName } from './csv';

export const PAYROLL_COLUMNS = ['이름', '고용 형태', '시급', '근무일수', '근무시간', '연차시간', '기본급', '주휴수당', '연장 가산', '야간 가산', '합계'];

/** 이 달에 받을 것이 있는 사람만. 이웃 달 주 때문에 줄만 있고 전부 0인 사람은 뺀다(0이라 합계는 그대로다) */
export const payrollRows = (r: ScheduleReport): ReportWorker[] =>
  (r.workers ?? []).filter((w) => w.workHours > 0 || w.leaveHours > 0 || w.totalPay > 0);

const hrs = (h: number) => Math.round(h * 100) / 100;

/** 표와 CSV가 같이 쓰는 한 줄 */
export const payrollCells = (w: ReportWorker): (string | number)[] => [
  w.name,
  w.employmentType === 'FULL_TIME' ? '직원' : '알바생',
  w.hourlyWage,
  w.workDays,
  hrs(w.workHours),
  hrs(w.leaveHours),
  w.basePay,
  w.weeklyHolidayPay,
  w.overtimePremium,
  w.nightPremium,
  w.totalPay,
];

/** 합계 줄은 서버 summary 값이다. summary에 없는 칸(시급·근무일수·연차시간)은 비운다 */
export const payrollTotals = (r: ScheduleReport): (string | number)[] => [
  '합계', '', '', '', hrs(r.summary.totalWorkHours), '',
  r.summary.basePay, r.summary.weeklyHolidayPay, r.summary.overtimePremium, r.summary.nightPremium, r.summary.totalLaborCost,
];

/** 머리 줄, 사람별 줄, 합계 줄. CSV 규칙(BOM, CRLF, 따옴표, 수식 막기)은 lib/csv.ts */
export const payrollCsv = (r: ScheduleReport) => csv([PAYROLL_COLUMNS, ...payrollRows(r).map(payrollCells), payrollTotals(r)]);

/** 급여_2027-01_매장이름.csv */
export const payrollFileName = (month: string, storeName: string) => csvFileName('급여', month, storeName);
