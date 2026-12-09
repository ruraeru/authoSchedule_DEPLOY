import { describe, expect, it } from 'vitest';
import type { ReportWorker, ScheduleReport } from '../../types';
import { payrollCsv, payrollFileName, payrollRows } from '../payroll';

const worker = (o: Partial<ReportWorker>): ReportWorker => ({
  workerId: 1, name: '김알바', employmentType: 'PART_TIME', hourlyWage: 10700, workDays: 5, workHours: 20,
  leaveHours: 0, basePay: 214000, weeklyHolidayPay: 42800, overtimePremium: 0, nightPremium: 0, totalPay: 256800, ...o,
});

const report = (workers: ReportWorker[]): ScheduleReport => ({
  scheduleId: 1, month: '2027-01', status: 'DRAFT', premiumApplied: true, warnings: [], workers,
  summary: {
    totalWorkHours: 1234.5, basePay: 1234567, weeklyHolidayPay: 42800, overtimePremium: 0, nightPremium: 5350,
    totalLaborCost: 1282717, holidayPayTargetCount: 1, holidayPayTargets: [],
  },
});

const lines = (csv: string) => csv.slice(1).split('\r\n');

describe('payrollCsv', () => {
  it('BOM으로 시작하고 줄 끝은 전부 CRLF다', () => {
    const csv = payrollCsv(report([worker({})]));
    expect(csv.charCodeAt(0)).toBe(0xfeff);
    expect([...new TextEncoder().encode(csv).slice(0, 3)]).toEqual([0xef, 0xbb, 0xbf]);
    expect(csv.endsWith('\r\n')).toBe(true);
    expect(csv.replace(/\r\n/g, '')).not.toMatch(/[\r\n]/);
    expect(lines(csv)).toHaveLength(4); // 머리, 한 사람, 합계, 끝의 빈 칸
  });

  it('머리 줄과 숫자: 원은 정수, 시간은 소수 둘째 자리까지, 천 단위 쉼표 없음', () => {
    const csv = payrollCsv(report([worker({ workHours: 20.333333, leaveHours: 8, employmentType: 'FULL_TIME' })]));
    expect(lines(csv)[0]).toBe('이름,고용 형태,시급,근무일수,근무시간,연차시간,기본급,주휴수당,연장 가산,야간 가산,합계');
    expect(lines(csv)[1]).toBe('김알바,직원,10700,5,20.33,8,214000,42800,0,0,256800');
  });

  it('합계 줄은 서버 summary 값이다', () => {
    expect(lines(payrollCsv(report([worker({})])))[2]).toBe('합계,,,,1234.5,,1234567,42800,0,5350,1282717');
  });

  it('쉼표·따옴표·줄바꿈이 든 이름은 따옴표로 감싼다', () => {
    expect(lines(payrollCsv(report([worker({ name: '김,"철"수' })])))[1]).toMatch(/^"김,""철""수",알바생,/);
    expect(payrollCsv(report([worker({ name: '두\n줄' })]))).toContain('"두\n줄",알바생');
  });

  it('= + - @ 탭 CR 로 시작하는 이름은 수식이 되지 않게 작은따옴표를 붙인다', () => {
    const first = (name: string) => payrollCsv(report([worker({ name })])).split('\r\n')[1];
    expect(first('=1+1')).toMatch(/^'=1\+1,/);
    expect(first('+82')).toMatch(/^'\+82,/);
    expect(first('-cmd')).toMatch(/^'-cmd,/);
    expect(first('@SUM(A1)')).toMatch(/^'@SUM\(A1\),/);
    expect(payrollCsv(report([worker({ name: '\t=1' })]))).toContain("\r\n'\t=1,");
    expect(payrollCsv(report([worker({ name: '\r=1' })]))).toContain(`\r\n"'\r=1",`);
    expect(payrollCsv(report([worker({ name: '=HYPERLINK("http://x","y")' })]))).toContain(`\r\n"'=HYPERLINK(""http://x"",""y"")",`);
  });

  it('이웃 달 주 때문에 줄만 있고 전부 0인 사람은 뺀다', () => {
    const r = report([worker({}), worker({ workerId: 2, name: '0원', workDays: 0, workHours: 0, basePay: 0, weeklyHolidayPay: 0, totalPay: 0 })]);
    expect(payrollRows(r).map((w) => w.workerId)).toEqual([1]);
    expect(lines(payrollCsv(r))).toHaveLength(4);
  });
});

describe('payrollFileName', () => {
  it('급여_달_매장이름.csv', () => {
    expect(payrollFileName('2027-01', '카페 커푸치노 성수점')).toBe('급여_2027-01_카페_커푸치노_성수점.csv');
  });
  it('파일 이름에 못 쓰는 글자를 지우고, 남는 것이 없으면 "매장"', () => {
    expect(payrollFileName('2027-01', 'a/b\\c:d*e?f"g<h>i|j')).toBe('급여_2027-01_abcdefghij.csv');
    expect(payrollFileName('2027-01', ' ../ ')).toBe('급여_2027-01_매장.csv');
  });
});
