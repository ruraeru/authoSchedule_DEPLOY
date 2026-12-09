import { describe, expect, it } from 'vitest';
import type { AttendanceMonth, AttendanceRow } from '../../types';
import { attendanceCsv, attendanceFileName, attendanceLabel, attendanceWarn, workedLabel } from '../attendance';

const row = (o: Partial<AttendanceRow>): AttendanceRow => ({
  id: 1, shiftId: 's1', staffId: 1, staffName: '김알바', date: '2027-01-12', start: '09:00', end: '13:00',
  clockIn: '09:02', clockOut: '13:05', workedMinutes: 243, lateMinutes: 0, status: 'DONE', statusText: '정상', edited: false, ...o,
});
const noShow = row({ id: null, clockIn: null, clockOut: null, workedMinutes: null, status: 'NO_SHOW', statusText: '미출근' });
const month = (rows: AttendanceRow[]): AttendanceMonth => ({
  month: '2027-01', rows, totals: [{ staffId: 1, staffName: '김알바', lateCount: 1, noShowCount: 2, workedMinutes: 250 }],
});
const lines = (csv: string) => csv.slice(1).split('\r\n');

describe('attendanceCsv', () => {
  it('급여 CSV와 같은 규칙: BOM으로 시작하고 줄 끝은 전부 CRLF다', () => {
    const csv = attendanceCsv(month([row({})]));
    expect(csv.charCodeAt(0)).toBe(0xfeff);
    expect(csv.endsWith('\r\n')).toBe(true);
    expect(csv.replace(/\r\n/g, '')).not.toMatch(/[\r\n]/);
  });

  it('근무별 줄, 빈 줄, 사람별 합계(실근무는 시간, 소수 둘째 자리)', () => {
    const csv = attendanceCsv(month([row({ edited: true }), noShow]));
    expect(lines(csv)).toEqual([
      '날짜,이름,계획,출근,퇴근,실근무(분),상태,수정',
      '2027-01-12,김알바,09:00–13:00,09:02,13:05,243,정상,수정됨',
      '2027-01-12,김알바,09:00–13:00,,,,미출근,',
      '',
      '이름,지각,미출근,실근무(시간)',
      '김알바,1,2,4.17',
      '',
    ]);
  });

  it('쉼표·따옴표가 든 이름은 감싸고, 수식처럼 시작하는 이름에는 작은따옴표를 붙인다', () => {
    expect(lines(attendanceCsv(month([row({ staffName: '김,"철"수' })])))[1]).toMatch(/^2027-01-12,"김,""철""수",/);
    expect(lines(attendanceCsv(month([row({ staffName: '=1+1' })])))[1]).toMatch(/^2027-01-12,'=1\+1,/);
    expect(lines(attendanceCsv(month([row({ staffName: '@SUM(A1)' })])))[1]).toContain(",'@SUM(A1),");
  });
});

describe('화면 글', () => {
  it('파일 이름은 출퇴근_달_매장이름.csv', () => {
    expect(attendanceFileName('2027-01', '카페 커푸치노 성수점')).toBe('출퇴근_2027-01_카페_커푸치노_성수점.csv');
  });
  it('실근무 분을 시간·분으로', () => {
    expect(workedLabel(243)).toBe('4시간 3분');
    expect(workedLabel(null)).toBe('');
  });
  it('대시보드 한 줄', () => {
    expect(attendanceLabel(row({}))).toBe('출근 09:02 · 퇴근 13:05');
    expect(attendanceLabel(row({ clockOut: null, lateMinutes: 12, status: 'WORKING', statusText: '근무 중 · 지각 12분' }))).toBe('출근 09:02 · 지각 12분');
    expect(attendanceLabel(row({ clockOut: null, status: 'NO_CLOCK_OUT', statusText: '퇴근 누락' }))).toBe('출근 09:02 · 퇴근 누락');
    expect(attendanceLabel(noShow)).toBe('미출근');
    expect(attendanceLabel(row({ id: null, clockIn: null, clockOut: null, status: 'BEFORE', statusText: '출근 전' }))).toBe('출근 전');
  });
  it('지각·미출근·퇴근 누락만 눈에 띄게 한다', () => {
    expect(attendanceWarn(row({}))).toBe(false);
    expect(attendanceWarn(row({ lateMinutes: 6 }))).toBe(true);
    expect(attendanceWarn(noShow)).toBe(true);
    expect(attendanceWarn(row({ status: 'ORPHAN' }))).toBe(false);
  });
});
