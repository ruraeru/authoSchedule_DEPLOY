// 알바생 링크(/s/{코드}) API. 사장님 로그인(쿠키)과 따로, 알바생 토큰을 이 기기에 저장해 헤더로 보낸다.
import type { DeductionType, Deductions, Part, Shift, Staff } from '../types';
import { failure, netFetch } from './errors';

export interface PortalName {
  id: number;
  name: string;
  hasPin: boolean;
}
export interface PortalSession {
  token: string;
  staffId: number;
  name: string;
}
export interface PortalMe {
  storeName: string;
  /** 서버는 이 화면이 읽는 칸만 준다(시급·전화번호 등은 오지 않는다) */
  staff: Pick<Staff, 'id' | 'name' | 'employmentType' | 'availableParts' | 'monthParts' | 'daysOff' | 'availabilitySubmittedAt'>;
  parts: Part[];
}
export interface PortalSchedules {
  staff: PortalName[];
  parts: Part[];
  /** 확정된 근무표만, 최신 달부터 */
  months: { id: number; yearMonth: string; shifts: Shift[] }[];
  /** 확정 뒤 바뀐 내 근무(최근 14일, 최신 먼저). 옛 백엔드에는 없다 */
  changes?: PortalChange[];
  /** 내 대타 요청(열린 것 전부 + 최근 14일 안에 처리된 것). 옛 백엔드에는 없다 */
  coverRequests?: PortalCover[];
  /** 오늘(과 지금 누를 수 있는 어제·내일) 내 근무의 출퇴근 기록. 옛 백엔드에는 없다 */
  attendance?: PortalAttendance[];
}
export interface PortalAttendance {
  shiftId: string;
  date: string;
  /** "HH:MM", 아직 안 눌렀으면 null */
  clockIn: string | null;
  clockOut: string | null;
}
export interface PortalCover {
  id: number;
  /** 열린 요청일 때만 있다 */
  shiftId: string | null;
  date: string;
  /** 예: "1/5(화) 오픈 08:00–12:00" */
  summary: string;
  reason: string | null;
  /** CLOSED: 근무가 바뀌거나 날짜가 지나 닫힘 */
  status: 'OPEN' | 'APPROVED' | 'DECLINED' | 'CLOSED';
  createdAt: string;
}
export interface PortalChange {
  changedAt: string;
  kind: 'ADDED' | 'REMOVED' | 'CHANGED';
  date: string;
  /** 예: "1/5(화) 오픈 08:00–12:00 → 마감 17:00–22:00" */
  summary: string;
}

/** 내 급여 명세서 한 달: 그 달 확정 근무표 report 의 내 줄. 숫자는 전부 서버 값이다 */
export interface PortalPayslip {
  month: string;
  storeName: string;
  branch: string;
  name: string;
  hourlyWage: number;
  workDays: number;
  workHours: number;
  overtimeHours: number;
  nightHours: number;
  basePay: number;
  weeklyHolidayPay: number;
  overtimePremium: number;
  nightPremium: number;
  totalPay: number;
  /** 없으면 NONE 으로 본다 */
  deductionType?: DeductionType;
  deductions?: Deductions;
  netPay?: number;
  notes?: string[];
}

const key = (code: string) => `worker:${code}`;
/** 토큰이 거절돼 저장된 세션을 지웠을 때 window 에 내는 이벤트 이름 */
export const EXPIRED = 'worker-expired';

export const session = {
  get(code: string): PortalSession | null {
    try {
      return JSON.parse(localStorage.getItem(key(code)) ?? 'null');
    } catch {
      return null;
    }
  },
  set: (code: string, s: PortalSession) => localStorage.setItem(key(code), JSON.stringify(s)),
  clear: (code: string) => localStorage.removeItem(key(code)),
};

async function call<T>(code: string, method: string, path: string, body?: unknown): Promise<T> {
  const token = session.get(code)?.token;
  const res = await netFetch(`/api/public/s/${encodeURIComponent(code)}${path}`, {
    method,
    headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (!res.ok) {
    // PIN 초기화·링크 교체로 토큰이 끊겼다. 그 사이 다시 로그인했으면(토큰이 다르면) 건드리지 않는다
    if (res.status === 401 && token && session.get(code)?.token === token) {
      session.clear(code);
      window.dispatchEvent(new Event(EXPIRED));
    }
    throw await failure(res);
  }
  return res.status === 204 ? (undefined as T) : res.json();
}

export const portal = {
  entry: (code: string) => call<{ storeName: string; staff: PortalName[] }>(code, 'GET', ''),
  login: (code: string, staffId: number, pin: string) => call<PortalSession>(code, 'POST', '/login', { staffId, pin }),
  me: (code: string) => call<PortalMe>(code, 'GET', '/me'),
  /** month("YYYY-MM")가 있으면 availableParts 는 그 달만의 표로 저장되고 기본 표는 그대로다 */
  submit: (code: string, body: Pick<Staff, 'availableParts' | 'daysOff'> & { month?: string }) => call<PortalMe>(code, 'PUT', '/me/availability', body),
  /** 그 달만의 표를 지워 기본 표로 되돌린다 */
  removeMonth: (code: string, month: string) => call<PortalMe>(code, 'DELETE', `/me/availability/${month}`),
  schedules: (code: string) => call<PortalSchedules>(code, 'GET', '/schedules'),
  /** 내 근무 하나를 빼 달라고 사장님께 요청한다 */
  requestCover: (code: string, shiftId: string, reason: string) => call<PortalCover>(code, 'POST', '/cover-requests', { shiftId, reason }),
  cancelCover: (code: string, id: number) => call<void>(code, 'DELETE', `/cover-requests/${id}`),
  /** 출근·퇴근을 지금 시각으로 기록한다. 한 번씩만 되고 되돌릴 수 없다(사장님이 고친다) */
  clockIn: (code: string, shiftId: string) => call<PortalAttendance>(code, 'POST', '/attendance/clock-in', { shiftId }),
  clockOut: (code: string, shiftId: string) => call<PortalAttendance>(code, 'POST', '/attendance/clock-out', { shiftId }),
  /** 내 근무가 있는 확정 근무표의 달("YYYY-MM"), 최신 먼저 */
  payslipMonths: (code: string) => call<{ months: string[] }>(code, 'GET', '/me/payslips'),
  /** 그 달 확정 근무표가 없으면 404 */
  payslip: (code: string, month: string) => call<PortalPayslip>(code, 'GET', `/me/payslips/${month}`),
};
