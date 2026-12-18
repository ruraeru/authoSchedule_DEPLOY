// 백엔드 API(PRD §9, §10) 응답 형태를 따른다. 시각은 "HH:MM", 날짜는 "YYYY-MM-DD".

/** FULL_TIME = 직원(유동 근무, 계약 주 근로시간), PART_TIME = 알바생(파트 근무) */
export type EmploymentType = 'FULL_TIME' | 'PART_TIME';

export interface WorkTime {
  start: string;
  end: string;
}

export interface Staff {
  id: number;
  name: string;
  employmentType: EmploymentType;
  /** 화면 표시용 직함: 매니저, 정직원, 알바 등 */
  title: string;
  hourlyWage: number;
  isMinor: boolean;
  /** 알바생만 사용. 요일(0=월)별로 일할 수 있는 파트 id. 자동 생성은 이 안에서 필요한 인원만 배치한다(고른다고 반드시 배치하는 건 아님) */
  availableParts: string[][];
  /** 알바생만 사용. 달("YYYY-MM")별 가능 파트 표. 그 달에는 availableParts 대신 이 표를 쓴다(`partsOn`). 옛 백엔드에는 없다 */
  monthParts?: Record<string, string[][]>;
  /** 직원만 사용. 고정 근무 시간(출근–퇴근). 없으면 날마다 자유롭게 정한다 */
  /** 직원 고정 근무. 요일별(0=월) 출퇴근 시각, null이면 쉬는 날. 전체가 null이면 시간 자유 */
  workHours?: (WorkTime | null)[] | null;
  phone: string;
  /** 휴무 요청: 일할 수 없는 날짜(YYYY-MM-DD). 옛 데이터에는 없을 수 있다 */
  daysOff: string[];
  /** 알바생이 링크에서 PIN을 정했는지. 옛 백엔드에는 없다 */
  hasPin?: boolean;
  /** 알바생이 링크에서 가능 시간을 마지막으로 낸 시각(ISO). 미제출이면 null */
  availabilitySubmittedAt?: string | null;
  /** 퇴사 처리한 날(YYYY-MM-DD). 재직 중이면 null. 퇴사자는 지난 근무표에만 나온다 */
  retiredAt?: string | null;
  /** 급여 공제 방식. 빼고 보내면 생성은 NONE, 수정은 서버 값 유지. 옛 백엔드에는 없다 */
  deductionType?: DeductionType;
}

/** NONE = 공제 안 함, BUSINESS_3_3 = 사업소득 3.3%, INSURANCE_4 = 4대보험(근로자 부담분) */
export type DeductionType = 'NONE' | 'BUSINESS_3_3' | 'INSURANCE_4';

/** 서버가 계산한 공제(원, 10원 미만 절사). 프론트는 계산하지 않는다 */
export interface Deductions {
  incomeTax: number;
  localIncomeTax: number;
  nationalPension: number;
  healthInsurance: number;
  longTermCare: number;
  employmentInsurance: number;
  total: number;
}

export type PartTone = 'open' | 'middle' | 'close';

export interface Part {
  id: string;
  name: string;
  tone: PartTone;
  start: string;
  end: string;
  breakMinutes: number;
  /** 이 파트 시간대에 필요한 인원. 겹치는 파트는 더한다 */
  required: number;
}

export interface Store {
  id: number;
  name: string;
  branch: string;
  /** 사업장 규모 설정. AUTO면 구성원 수로 size를 정한다 */
  sizeMode: 'AUTO' | 'UNDER_5' | 'OVER_5';
  /** 실제 적용 규모. 저장할 때 sizeMode·구성원 수로 다시 정해진다 */
  size: 'UNDER_5' | 'OVER_5';
  /**
   * 평일 영업시간. 익일 마감은 close를 24시 넘겨 적는다(26:00 = 익일 02:00).
   * 백엔드도 같은 표기를 받는다(util/TimeCodec: DB에는 02:00으로 저장하고 시작보다 이르면 익일로 본다)
   */
  open: string;
  close: string;
  /** 주말·공휴일 영업시간. 익일 마감 표기는 평일과 같다 */
  weekendOpen: string;
  weekendClose: string;
  parts: Part[];
  minimumWage: number;
  /** 알바생 링크 코드: /s/{shareCode}. 옛 백엔드에는 없다 */
  shareCode?: string | null;
}

export interface Shift {
  id: string;
  staffId: number;
  date: string;
  start: string;
  end: string;
  /** 알바생 파트 근무면 파트 id, 직원 유동 근무면 null */
  partId: string | null;
  breakStart: string | null;
  breakMinutes: number;
  /** 직원 근무 시간 미정. start/end는 AI 추천값 */
  tentative: boolean;
}

export interface Leave {
  id: string;
  staffId: number;
  date: string;
  type: 'ANNUAL';
}

export type WeeklyHolidayPolicy = 'MINIMIZE' | 'ALLOW';
export type Priority = 'FAIRNESS' | 'COST';

export type Engine = 'RULE' | 'AI';

/** 서버가 저장된 근무표로 계산한 인건비. GET /schedules/{id}/report 의 summary와 같다. 옛 백엔드에는 없다 */
export interface ScheduleTotals {
  totalWorkHours: number;
  basePay: number;
  weeklyHolidayPay: number;
  overtimePremium: number;
  nightPremium: number;
  totalLaborCost: number;
  holidayPayTargetCount: number;
}

export interface Schedule {
  id: number;
  periodStart: string;
  periodEnd: string;
  status: 'DRAFT' | 'CONFIRMED';
  source: 'AI' | 'TEMPLATE' | 'MANUAL';
  policy: { weeklyHolidayPay: WeeklyHolidayPolicy; priority: Priority };
  shifts: Shift[];
  leaves: Leave[];
  /** AI 브리핑 또는 규칙 생성기 요약("자동 생성: 근무 96건 배치, …") */
  aiComment: string;
  /** 생성 방식. source가 AI여도 RULE이면 자동 생성. 옛 데이터는 null/없음 */
  engine?: Engine | null;
  totals?: ScheduleTotals;
  updatedAt: string;
  /** 낙관적 잠금 버전. 저장할 때 그대로 돌려보낸다. 옛 백엔드에는 없다 */
  version?: number;
  /** 확정된 근무표를 고쳐 저장한 응답에서만: 이번 저장으로 근무가 바뀐 사람 수 */
  changedWorkers?: number;
}

/** AI 생성은 서버가 뒤에서 만든다. 지금 매장의 마지막 생성 상태 */
export interface Generation {
  state: 'NONE' | 'RUNNING' | 'DONE' | 'FAILED';
  periodStart: string | null;
  elapsedSeconds: number;
  error: string | null;
  scheduleId: number | null;
}

export interface GenerateRequest {
  periodStart: string;
  weeklyHolidayPay: WeeklyHolidayPolicy;
  priority: Priority;
  /** 생략하면 서버가 RULE */
  engine?: Engine;
}

export interface Template {
  id: number;
  name: string;
  createdAt: string;
  /** 날짜 대신 요일(0=월)로 저장해 다른 달의 같은 요일마다 적용한다 */
  shifts: (Omit<Shift, 'id' | 'date'> & { dayIndex: number })[];
  leaves: (Omit<Leave, 'id' | 'date'> & { dayIndex: number })[];
}

export type Severity = 'error' | 'warning' | 'info';

export interface Issue {
  ruleId: string;
  severity: Severity;
  message: string;
  staffId?: number;
  shiftId?: string;
  date?: string;
}

/** GET /api/stores: 매장 전환 목록 */
export interface StoreSummary {
  id: number;
  name: string;
  branch: string;
}

export interface User {
  name: string;
  email: string;
  /** false면 이메일 인증 전. 이 값이 생기기 전에 로그인해 둔 브라우저에는 없을 수 있다(안내를 띄우지 않는다) */
  emailVerified?: boolean;
}

/** GET /api/schedules/{id}/report: 저장된 근무표 기준, 서버가 계산한 인건비 (금액 원) */
export interface ScheduleReport {
  scheduleId: number;
  month: string;
  status: Schedule['status'];
  /** 5인 이상이라 연장·야간 가산을 계산에 넣었는지 */
  premiumApplied: boolean;
  /** 그 달에 적용되는 법정 최저시급(2026 10,320 / 2027 10,700). 옛 백엔드에는 없다 */
  minimumWage?: number;
  belowMinimumWage?: { workerId: number; name: string; hourlyWage: number }[];
  summary: ScheduleTotals & {
    holidayPayTargets: { workerId: number; name: string; qualifyingWeeks: number }[];
    /** 공제 합계·실지급 합계. 옛 백엔드에는 없다 */
    totalDeductions?: number;
    totalNetPay?: number;
  };
  /** 이번 달 줄이 있는데 공제 방식이 NONE인 사람. 옛 백엔드에는 없다 */
  deductionUnset?: { workerId: number; name: string }[];
  /** 사람별 줄. summary와 같은 계산에서 나와 더하면 summary와 같다. 그 근무표에 근무가 남은 퇴사자도 들어 있다 */
  workers: ReportWorker[];
  warnings: string[];
}

export interface ReportWorker {
  workerId: number;
  name: string;
  employmentType: EmploymentType;
  hourlyWage: number;
  /** 이 달에 실제 근무가 있는 날 수(연차만 있는 날 제외) */
  workDays: number;
  /** 휴게를 뺀 근무시간 */
  workHours: number;
  /** 유급 연차 시간(직원). 기본급에 들어 있다 */
  leaveHours: number;
  basePay: number;
  weeklyHolidayPay: number;
  overtimePremium: number;
  nightPremium: number;
  totalPay: number;
  /** 공제 방식·공제·실지급액. 옛 백엔드에는 없다 */
  deductionType?: DeductionType;
  deductions?: Deductions;
  netPay?: number;
}

/** 출퇴근 기록 한 줄 = 계획된 근무 하나(기록이 없으면 id·시각이 null) 또는 근무표에 없는 기록(shiftId null). 계산은 서버가 한다 */
export interface AttendanceRow {
  id: number | null;
  shiftId: string | null;
  staffId: number;
  staffName: string;
  date: string;
  /** 계획 시각 */
  start: string;
  end: string;
  /** "HH:MM" */
  clockIn: string | null;
  clockOut: string | null;
  workedMinutes: number | null;
  /** 지각이 아니면 0 (계획 시작보다 5분 넘게 늦은 분 수) */
  lateMinutes: number;
  status: 'BEFORE' | 'WORKING' | 'DONE' | 'NO_SHOW' | 'NO_CLOCK_OUT' | 'ORPHAN';
  /** 화면에 그대로 쓰는 글: 정상, 지각 6분, 미출근, 퇴근 누락, 근무표에 없는 기록 … */
  statusText: string;
  /** 사장님이 넣거나 고친 기록 */
  edited: boolean;
}
export interface AttendanceTotal {
  staffId: number;
  staffName: string;
  lateCount: number;
  noShowCount: number;
  workedMinutes: number;
}
export interface AttendanceMonth {
  month: string;
  rows: AttendanceRow[];
  totals: AttendanceTotal[];
}

/** 사장님이 처리할 대타 요청 한 건 */
export interface CoverRequest {
  id: number;
  staffId: number;
  staffName: string;
  date: string;
  start: string;
  end: string;
  /** 예: "1/5(화) 오픈 08:00–12:00" */
  summary: string;
  reason: string | null;
  createdAt: string;
  /** 요청한 사람을 뺀 재직자. blocked 가 있으면 넘겨받을 수 없고 그 이유다 */
  candidates: { id: number; name: string; blocked: string | null }[];
}
