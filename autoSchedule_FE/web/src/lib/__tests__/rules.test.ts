import { describe, expect, it } from 'vitest';
import { SEED_WEEK, seedStaff, seedStore, seedWeek as seedSchedule } from './fixtures';
import type { Shift, Staff } from '../../types';
import { canWork, fixedShifts, gaps, hoursOn, minBreakFor, partBreakFor, partsOn, partsTable, requiredAt, requiredBreak, sizeOf, sortByPart, sortParts, sortShifts, validate, withTimes } from '../rules';
import { storeError } from '../../pages/settings/fields';
import { datesBetween, dayIndex, monthEnd, weekDates, weeksOf } from '../time';
import { autoFill } from '../autofill';

const dates = weekDates(seedSchedule.periodStart);
const FRI = '2026-11-06';

describe('휴게시간 (R-04)', () => {
  it('근로 4시간 이상 30분, 8시간 이상 1시간', () => {
    expect(requiredBreak(239)).toBe(0);
    expect(requiredBreak(240)).toBe(30);
    expect(requiredBreak(480)).toBe(60);
  });
  it('체류 시간 기준 최소 휴게', () => {
    expect(minBreakFor(210)).toBe(0); // 3.5h
    expect(minBreakFor(240)).toBe(30); // 4h → 3.5h 근로
    expect(minBreakFor(540)).toBe(60); // 9h → 8h 근로
  });
  it('출퇴근을 바꾸면 휴게를 다시 맞춘다', () => {
    const s: Shift = { id: 'x', staffId: 1, date: FRI, start: '09:00', end: '12:00', partId: null, breakStart: null, breakMinutes: 0, tentative: false };
    const next = withTimes(s, '09:00', '18:00');
    expect(next.breakMinutes).toBe(60);
    expect(next.breakStart).toBe('13:00');
  });
  it('사업장 규모: 자동은 구성원 5명부터 5인 이상, 수동은 그대로', () => {
    expect([sizeOf('AUTO', 4), sizeOf('AUTO', 5), sizeOf('UNDER_5', 9), sizeOf('OVER_5', 0)]).toEqual(['UNDER_5', 'OVER_5', 'UNDER_5', 'OVER_5']);
  });
  it('파트 휴게 기본값은 4시간당 30분', () => {
    expect([180, 240, 300, 480, 600].map(partBreakFor)).toEqual([0, 30, 30, 60, 60]);
  });
});

describe('예시 근무표 검증', () => {
  const v = validate(seedSchedule, seedStaff, seedStore, dates);

  it('위반은 박하은 토요일 가능 시간 외 배치 1건', () => {
    const errors = v.issues.filter((i) => i.severity === 'error');
    expect(errors).toHaveLength(1);
    expect(errors[0]).toMatchObject({ ruleId: 'R-01', staffId: 5, date: '2026-11-07' });
  });

  it('서하린 토요일 시간 미정 → 확정 불가', () => {
    expect(v.tentativeCount).toBe(1);
    expect(v.canConfirm).toBe(false);
  });

  it('직원 주간 집계: 확정·미정·연차를 나눠 센다', () => {
    expect(v.weeks.get(dates[0])!.get(1)).toMatchObject({ workMin: 40 * 60, tentativeMin: 0, overtimeMin: 0 });
    expect(v.weeks.get(dates[0])!.get(2)).toMatchObject({ workMin: 24 * 60, tentativeMin: 8 * 60, leaveMin: 8 * 60 });
  });

  it('휴게 구간은 인원 부족으로 세지 않는다 (오픈 혼자인 목·일)', () => {
    expect(dates.flatMap((d) => gaps(v.coverageByDate[d]))).toEqual([]);
  });
});

describe('연소자 (R-05, R-06)', () => {
  it('1일 7시간 초과와 22시 이후 근무를 막는다', () => {
    const minor: Shift = { id: 'm', staffId: 10, date: FRI, start: '13:00', end: '22:30', partId: null, breakStart: '17:00', breakMinutes: 60, tentative: false };
    const v = validate({ ...seedSchedule, shifts: [minor] }, seedStaff, seedStore, dates);
    const ids = v.issues.filter((i) => i.staffId === 10 && i.severity === 'error').map((i) => i.ruleId);
    expect(ids).toEqual(expect.arrayContaining(['R-05', 'R-06']));
  });
});

describe('한 달 기간', () => {
  it('말일과 월~일 주 나누기: 달 경계 밖 요일은 비운다', () => {
    expect(monthEnd('2026-02-01')).toBe('2026-02-28');
    const weeks = weeksOf(datesBetween('2026-11-01', monthEnd('2026-11-01')));
    expect(weeks).toHaveLength(6);
    expect(weeks[0]).toEqual([null, null, null, null, null, null, '2026-11-01']);
    expect(weeks[5][0]).toBe('2026-11-30');
    expect(weeks[5].slice(1).every((d) => d === null)).toBe(true);
  });

  it('주간 집계는 주마다 따로 한다', () => {
    const month = datesBetween('2026-11-01', '2026-11-30');
    const v = validate(seedSchedule, seedStaff, seedStore, month);
    expect(v.weeks.size).toBe(6);
    expect(v.weeks.get('2026-11-02')!.get(1)!.workMin).toBe(40 * 60);
    expect(v.weeks.get('2026-11-09')!.get(1)!.workMin).toBe(0);
  });
});

describe('매장 설정 검증', () => {
  it('영업시간·파트 시간이 어긋나면 저장을 막는다', () => {
    expect(storeError(seedStore)).toBeNull();
    expect(storeError({ ...seedStore, open: '22:00', close: '08:00' })).toMatch('평일 영업 종료');
    expect(storeError({ ...seedStore, weekendOpen: '23:00' })).toMatch('주말·공휴일');
    // 익일 마감(26:00 = 익일 02:00)은 통과, 24시간 넘으면 막는다
    expect(storeError({ ...seedStore, open: '18:00', close: '26:00', weekendClose: '27:00' })).toBeNull();
    expect(storeError({ ...seedStore, open: '08:00', close: '33:00' })).toMatch('24시간');
    const late = { ...seedStore.parts[2], end: '23:00' };
    expect(storeError({ ...seedStore, parts: [late] })).toBeNull();
    expect(storeError({ ...seedStore, parts: [{ ...late, name: ' ' }] })).toMatch('이름');
    // 익일 마감 파트(30:00 = 익일 06:00)는 통과, 24시간 넘으면 막는다
    expect(storeError({ ...seedStore, parts: [{ ...late, start: '22:00', end: '30:00' }] })).toBeNull();
    expect(storeError({ ...seedStore, parts: [{ ...late, start: '06:00', end: '31:00' }] })).toMatch('24시간');
  });
});

describe('영업시간 평일 / 주말·공휴일', () => {
  it('토·일과 공휴일은 주말 영업시간을 쓴다', () => {
    const store = { ...seedStore, weekendOpen: '10:00', weekendClose: '20:00' };
    expect(hoursOn(store, '2026-11-06')).toEqual({ open: '08:00', close: '22:00' }); // 금
    expect(hoursOn(store, '2026-11-07')).toEqual({ open: '10:00', close: '20:00' }); // 토
    expect(hoursOn(store, '2026-10-09')).toEqual({ open: '10:00', close: '20:00' }); // 한글날(금)
  });
});

describe('근무 가능 파트 (R-01)', () => {
  const park = seedStaff.find((s) => s.id === 5)!; // 토요일 오픈·미들만 가능
  const sat = '2026-11-07';
  it('알바생은 그 요일에 고른 파트만, 직접 입력은 고른 파트 시간 안만 가능', () => {
    expect(canWork(park, seedStore, { date: sat, start: '17:00', end: '22:00', partId: 'CLOSE' })).toBe(false);
    expect(canWork(park, seedStore, { date: sat, start: '12:00', end: '17:00', partId: 'MIDDLE' })).toBe(true);
    expect(canWork(park, seedStore, { date: sat, start: '10:00', end: '16:00', partId: null })).toBe(true);
    expect(canWork(park, seedStore, { date: sat, start: '16:00', end: '18:00', partId: null })).toBe(false);
  });
  it('직원은 언제나 가능', () => {
    expect(canWork(seedStaff[0], seedStore, { date: sat, start: '06:00', end: '23:00', partId: null })).toBe(true);
  });
});

describe('fixedShifts', () => {
  it('필요 인원은 그 시각을 덮는 파트들의 합', () => {
    const extra = { ...seedStore.parts[1], id: 'PEAK', start: '12:00', end: '14:00', required: 2 };
    const store = { ...seedStore, parts: [...seedStore.parts, extra] };
    expect([requiredAt(store, 11 * 60), requiredAt(store, 13 * 60), requiredAt(store, 15 * 60)]).toEqual([1, 3, 1]);
  });

  it('직원 고정 근무를 요일별로 깔고 쉬는 날은 뺀다', () => {
    // 월 10–19, 수 13–22, 나머지 쉼
    const workHours = [{ start: '10:00', end: '19:00' }, null, { start: '13:00', end: '22:00' }, null, null, null, null];
    const staff = seedStaff.map((s) => (s.id === 1 ? { ...s, workHours } : s));
    let n = 0;
    const out = fixedShifts(seedStore, staff, weekDates(SEED_WEEK), () => `t${++n}`).filter((s) => s.staffId === 1);
    expect(out.map((s) => [s.staffId, s.date, s.start, s.end])).toEqual([
      [1, '2026-11-02', '10:00', '19:00'],
      [1, '2026-11-04', '13:00', '22:00'],
    ]);
    expect(out[0].breakStart).not.toBeNull();
  });
});

describe('autoFill', () => {
  const dates = weekDates(SEED_WEEK);
  let n = 0;
  const out = autoFill(seedStore, seedStaff, dates, [], [], () => `a${++n}`);
  const byStaff = (id: number) => out.filter((s) => s.staffId === id);

  it('알바생은 그 요일에 고른 파트마다 빠짐없이 넣는다', () => {
    for (const st of seedStaff.filter((s) => s.employmentType === 'PART_TIME'))
      for (const date of dates) {
        const want = seedStore.parts.filter((p) => st.availableParts[dayIndex(date)].includes(p.id)).map((p) => [p.id, p.start, p.end]);
        expect(byStaff(st.id).filter((s) => s.date === date).map((s) => [s.partId, s.start, s.end])).toEqual(want);
      }
  });

  it('있는 근무는 그대로 두고, 연차인 날은 넣지 않는다', () => {
    const kept = seedSchedule.shifts.slice(0, 3);
    const leave = { id: 'l', staffId: 3, date: dates[1], type: 'ANNUAL' as const };
    const res = autoFill(seedStore, seedStaff, dates, kept, [leave], () => `b${++n}`);
    expect(res).toEqual(expect.arrayContaining(kept));
    expect(res).toEqual(sortShifts(res));
    expect(res.some((s) => s.staffId === 3 && s.date === dates[1])).toBe(false);
  });

  it('같은 파트 근무가 이미 있으면 또 넣지 않는다', () => {
    const again = autoFill(seedStore, seedStaff, dates, out, [], () => `c${++n}`);
    expect(again).toHaveLength(out.length);
  });
});

describe('파트 정렬', () => {
  it('시작 시각 순, 같으면 끝나는 시각 순', () => {
    const mk = (id: string, start: string, end: string) => ({ ...seedStore.parts[0], id, start, end });
    expect(sortParts([mk('a', '15:00', '19:00'), mk('b', '12:00', '17:00'), mk('c', '08:00', '14:00'), mk('d', '08:00', '12:00')]).map((p) => p.id)).toEqual(['d', 'c', 'b', 'a']);
  });

  it('알바생은 가장 이른 파트 → 첫 요일 → 등록 순, 파트 없으면 맨 뒤', () => {
    const [early, late] = sortParts(seedStore.parts);
    const mk = (id: number, days: Record<number, string>) => ({ ...seedStaff[2], id, availableParts: Array.from({ length: 7 }, (_, i) => (days[i] ? [days[i]] : [])) });
    const staff = [mk(1, {}), mk(2, { 0: late.id }), mk(3, { 2: early.id }), mk(4, { 0: early.id, 1: late.id }), mk(5, { 2: early.id })];
    expect(sortByPart(staff, [...seedStore.parts].reverse(), SEED_WEEK).map((s) => s.id)).toEqual([4, 3, 5, 2, 1]);
  });

  it('고정 근무는 파트 순서와 상관없이 날짜·시작 시각 순으로 나온다', () => {
    const store = { ...seedStore, parts: [...seedStore.parts].reverse() };
    let n = 0;
    const out = fixedShifts(store, [...seedStaff].reverse(), weekDates(SEED_WEEK), () => `s${++n}`);
    expect(out.length).toBeGreaterThan(1);
    expect(out).toEqual(sortShifts(out));
    expect(out.map((s) => `${s.date} ${s.start}`)).toEqual(out.map((s) => `${s.date} ${s.start}`).sort());
  });
});

describe('휴무 요청', () => {
  const OFF = '2026-11-04'; // 수요일
  const withOff = (i: number) => ({ ...seedStaff[i], daysOff: [OFF] });

  it('canWork: 휴무일이면 직원도 알바생도 불가, 다른 날은 그대로', () => {
    expect(canWork(withOff(0), seedStore, { date: OFF, start: '10:00', end: '18:00', partId: null })).toBe(false);
    expect(canWork(withOff(2), seedStore, { date: OFF, start: '08:00', end: '12:00', partId: 'OPEN' })).toBe(false);
    expect(canWork(withOff(2), seedStore, { date: '2026-11-05', start: '08:00', end: '12:00', partId: 'OPEN' })).toBe(true);
  });
  it('daysOff가 없는 옛 데이터는 빈 목록으로 본다', () => {
    const old = { ...seedStaff[0], daysOff: undefined } as unknown as typeof seedStaff[0];
    expect(canWork(old, seedStore, { date: OFF, start: '10:00', end: '18:00', partId: null })).toBe(true);
  });
  it('fixedShifts: 휴무일에는 고정 근무를 깔지 않는다', () => {
    const staff = [withOff(0), withOff(2)];
    let n = 0;
    const out = fixedShifts(seedStore, staff, weekDates(SEED_WEEK), () => `d${++n}`);
    expect(out.some((s) => s.date === OFF)).toBe(false);
    expect(out.some((s) => s.date === '2026-11-03')).toBe(true);
  });
  it('validate: 휴무일 근무는 R-01 오류로 휴무 요청임을 알린다', () => {
    const shift: Shift = { id: 'off1', staffId: 3, date: OFF, start: '08:00', end: '12:00', partId: 'OPEN', breakStart: null, breakMinutes: 30, tentative: false };
    const v = validate({ ...seedSchedule, shifts: [shift] }, [withOff(2)], seedStore, dates);
    const r01 = v.issues.filter((i) => i.ruleId === 'R-01' && i.shiftId === 'off1');
    expect(r01).toHaveLength(1);
    expect(r01[0].severity).toBe('error');
    expect(r01[0].message).toContain('휴무 요청');
  });
});

describe('달별 가능 파트 (이번 달만 다른 가능 시간)', () => {
  // 기본: 매일 오픈·미들·마감. 2026-11 에는 월요일 마감만. 2026-11-02 는 월요일
  const nov = Array.from({ length: 7 }, (_, d) => (d === 0 ? ['CLOSE'] : []));
  const kim = { ...seedStaff[2], monthParts: { '2026-11': nov } };
  const MON = '2026-11-02';
  const open = { start: '08:00', end: '12:00', partId: 'OPEN' };
  const close = { start: '17:00', end: '22:00', partId: 'CLOSE' };

  it('partsOn: 그 달 표가 있으면 기본 표 대신 쓰고, 다른 달과 달 표가 없는 사람은 기본 표', () => {
    expect(partsOn(kim, MON)).toEqual(['CLOSE']);
    expect(partsOn(kim, '2026-11-03')).toEqual([]); // 달 표에 없는 요일은 기본 표로 돌아가지 않는다
    expect(partsOn(kim, '2026-12-07')).toEqual(['OPEN', 'MIDDLE', 'CLOSE']);
    expect(partsOn(seedStaff[2], MON)).toEqual(['OPEN', 'MIDDLE', 'CLOSE']);
    expect(partsTable(kim, '2026-11-01')).toBe(nov);
    expect(partsTable(kim, '2026-12')).toBe(kim.availableParts);
  });

  it('canWork: 그 달에는 달 표만 본다. 휴무 요청은 달 표보다 우선', () => {
    expect(canWork(kim, seedStore, { date: MON, ...close })).toBe(true);
    expect(canWork(kim, seedStore, { date: MON, ...open })).toBe(false);
    expect(canWork(kim, seedStore, { date: MON, start: '18:00', end: '21:00', partId: null })).toBe(true);
    expect(canWork(kim, seedStore, { date: '2026-12-07', ...open })).toBe(true);
    expect(canWork({ ...kim, daysOff: [MON] }, seedStore, { date: MON, ...close })).toBe(false);
  });

  it('R-01: 달 표 밖의 근무는 오류, 달 표 안의 근무는 통과', () => {
    const shift = (id: string, p: typeof open): Shift => ({ id, staffId: kim.id, date: MON, breakStart: null, breakMinutes: 0, tentative: false, ...p });
    const check = (st: Staff, s: Shift) =>
      validate({ ...seedSchedule, shifts: [s], leaves: [] }, [st], seedStore, dates).issues.filter((i) => i.ruleId === 'R-01');
    expect(check(kim, shift('a', open)).map((i) => i.message)).toEqual([expect.stringContaining('근무 가능 파트가 아님')]);
    expect(check(kim, shift('b', close))).toEqual([]);
    expect(check(seedStaff[2], shift('c', open))).toEqual([]); // 달 표가 없으면 예전과 같다
  });

  it('fixedShifts·autoFill: 그 달은 달 표대로, 다음 달은 기본 표대로 채운다', () => {
    let n = 0;
    const uid = () => `m${++n}`;
    const week = fixedShifts(seedStore, [kim], weekDates(MON), uid);
    expect(week.map((s) => [s.date, s.partId])).toEqual([[MON, 'CLOSE']]);
    expect(fixedShifts(seedStore, [kim], ['2026-12-07'], uid).map((s) => s.partId)).toEqual(['OPEN', 'MIDDLE', 'CLOSE']);
    expect(autoFill(seedStore, [kim], weekDates(MON), [], [], uid).map((s) => [s.date, s.partId])).toEqual([[MON, 'CLOSE']]);
  });

  it('sortByPart: 그 달 표의 파트 순서로 나열한다', () => {
    const a = { ...seedStaff[2], id: 1, availableParts: Array.from({ length: 7 }, () => ['OPEN']), monthParts: { '2026-11': nov } };
    const b = { ...seedStaff[2], id: 2, availableParts: Array.from({ length: 7 }, () => ['MIDDLE']) };
    expect(sortByPart([a, b], seedStore.parts, '2026-11-01').map((s) => s.id)).toEqual([2, 1]);
    expect(sortByPart([a, b], seedStore.parts, '2026-12-01').map((s) => s.id)).toEqual([1, 2]);
  });
});
