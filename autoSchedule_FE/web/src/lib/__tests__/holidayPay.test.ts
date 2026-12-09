import { describe, expect, it } from 'vitest';
import type { Schedule, Shift } from '../../types';
import { validate } from '../rules';
import { datesBetween, isWeekendOrHoliday } from '../time';
import { seedStaff, seedStore } from './fixtures';

const store = { ...seedStore, size: 'UNDER_5' as const, sizeMode: 'UNDER_5' as const };
const worker = seedStaff[2]; // 알바생, 시급 10,320
const day = (date: string): Shift => ({ id: date, staffId: worker.id, date, start: '08:00', end: '17:00', partId: null, breakStart: '12:00', breakMinutes: 60, tentative: false });

// 2027-01-01은 금요일: 1/1–1/3은 월요일이 없는 토막 주, 서버는 1/4·11·18·25 주만 센다
const jan: Schedule = {
  id: 1, periodStart: '2027-01-01', periodEnd: '2027-01-31', status: 'DRAFT', source: 'MANUAL',
  policy: { weeklyHolidayPay: 'ALLOW', priority: 'FAIRNESS' }, aiComment: '', updatedAt: '',
  shifts: ['2027-01-01', '2027-01-02', '2027-01-03', '2027-01-04', '2027-01-05'].map(day), leaves: [],
};

describe('주휴수당: 월요일이 그 달에 있는 주만 센다', () => {
  const v = validate(jan, [worker], store, datesBetween(jan.periodStart, jan.periodEnd));

  it('월 첫 토막 주(1/1–1/3)는 24시간을 일해도 주휴 없음', () => {
    expect(v.weeks.get('2027-01-01')!.get(worker.id)).toMatchObject({ workMin: 24 * 60, weeklyHoliday: false });
  });
  it('1/4 주(16시간)만 주휴가 붙고 합계에 토막 주가 들어가지 않는다', () => {
    expect(v.weeks.get('2027-01-04')!.get(worker.id)!.weeklyHoliday).toBe(true);
    expect([...v.weeks.values()].filter((m) => m.get(worker.id)!.weeklyHoliday)).toHaveLength(1);
  });
  it('월요일에 시작하는 달의 첫 주는 그대로 센다', () => {
    const feb = { ...jan, periodStart: '2027-02-01', periodEnd: '2027-02-28', shifts: ['2027-02-01', '2027-02-02'].map(day) };
    expect(validate(feb, [worker], store, datesBetween(feb.periodStart, feb.periodEnd)).weeks.get('2027-02-01')!.get(worker.id)!.weeklyHoliday).toBe(true);
  });
});

describe('2027 공휴일', () => {
  it('설날 연휴와 대체공휴일', () => {
    expect(['2027-02-06', '2027-02-09', '2027-08-16', '2027-12-27'].every(isWeekendOrHoliday)).toBe(true);
    expect(isWeekendOrHoliday('2027-02-10')).toBe(false);
  });
});

describe('최저임금 S-06', () => {
  const run = (s = store) => validate(jan, [worker], s, datesBetween(jan.periodStart, jan.periodEnd)).issues.some((i) => i.ruleId === 'S-06');
  it('시급이 기준보다 낮을 때만 경고한다', () => {
    expect(run()).toBe(false); // 10,320 >= 10,320
    expect(run({ ...store, minimumWage: 10700 })).toBe(true);
  });
});
