// 출퇴근 기록: 서버가 계산한 줄(상태·지각·실근무 분)을 표와 CSV 모양으로 옮기기만 한다. 급여와는 무관하다
import type { AttendanceMonth, AttendanceRow, AttendanceTotal } from '../types';
import { csv, csvFileName } from './csv';

export const ATTENDANCE_COLUMNS = ['날짜', '이름', '계획', '출근', '퇴근', '실근무(분)', '상태', '수정'];
export const ATTENDANCE_TOTAL_COLUMNS = ['이름', '지각', '미출근', '실근무(시간)'];

export const attendanceCells = (r: AttendanceRow): (string | number)[] => [
  r.date, r.staffName, `${r.start}–${r.end}`, r.clockIn ?? '', r.clockOut ?? '', r.workedMinutes ?? '', r.statusText, r.edited ? '수정됨' : '',
];

export const attendanceTotalCells = (t: AttendanceTotal): (string | number)[] => [t.staffName, t.lateCount, t.noShowCount, Math.round((t.workedMinutes / 60) * 100) / 100];

/** 화면용: 243 → "4시간 3분" */
export const workedLabel = (min: number | null) => (min === null ? '' : `${Math.floor(min / 60)}시간 ${min % 60}분`);

/** 눈에 띄게 보여줄 줄: 지각·미출근·퇴근 누락 */
export const attendanceWarn = (r: AttendanceRow) => r.lateMinutes > 0 || r.status === 'NO_SHOW' || r.status === 'NO_CLOCK_OUT';

/** 대시보드 한 줄: "출근 전" / "출근 09:02 · 지각 12분" / "출근 09:02 · 퇴근 13:05" / "미출근" */
export const attendanceLabel = (r: AttendanceRow) => {
  if (!r.clockIn) return r.statusText;
  return [`출근 ${r.clockIn}`, r.clockOut ? `퇴근 ${r.clockOut}` : r.status === 'NO_CLOCK_OUT' && '퇴근 누락', r.lateMinutes > 0 && `지각 ${r.lateMinutes}분`]
    .filter(Boolean)
    .join(' · ');
};

/** 근무별 줄, 빈 줄, 사람별 합계 */
export const attendanceCsv = (m: AttendanceMonth) =>
  csv([ATTENDANCE_COLUMNS, ...m.rows.map(attendanceCells), [], ATTENDANCE_TOTAL_COLUMNS, ...m.totals.map(attendanceTotalCells)]);

/** 출퇴근_2027-01_매장이름.csv */
export const attendanceFileName = (month: string, storeName: string) => csvFileName('출퇴근', month, storeName);
