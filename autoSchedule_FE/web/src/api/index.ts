// REST API (PRD §10). Spring Boot 서버(/api)로 요청한다.
import type { AttendanceMonth, AttendanceRow, CoverRequest, GenerateRequest, Generation, Schedule, ScheduleReport, Staff, Store, StoreSummary, Template, User } from '../types';
import { sortParts } from '../lib/rules';
import { useAuth } from '../store/auth';
import { switchStore, useCurrentStore } from '../store/currentStore';
import { failure, netFetch } from './errors';

/** 진행 중인 토큰 재발급. 리프레시 토큰은 쓰면 바뀌므로 동시에 난 401들이 한 번만 재발급하게 공유한다 */
let refreshing: Promise<boolean> | null = null;
// 401만 세션 만료(false). 네트워크 오류·5xx 등은 던져서 로그인은 유지한 채 다시 시도할 수 있게 한다
const refresh = () =>
  (refreshing ??= netFetch('/api/auth/refresh', { method: 'POST', credentials: 'include' })
    .then(async (r) => {
      if (r.ok) return true;
      if (r.status === 401) return false;
      throw await failure(r);
    })
    .finally(() => setTimeout(() => (refreshing = null))));

/** 서버 CurrentStore.NOT_FOUND 와 같은 문장: X-Store-Id 로 보낸 매장이 없다(다른 기기에서 지워졌다) */
export const STORE_GONE = '선택한 매장을 찾을 수 없습니다.';

/**
 * 사장님 API는 모두 여기로 나간다. 고른 매장이 있으면 X-Store-Id 로 알린다(없으면 서버가 첫 매장을 쓴다).
 * 로그인(api/auth.ts, 위 refresh)과 알바생 링크(api/portal.ts)는 이 함수를 쓰지 않으므로 헤더가 붙지 않는다.
 */
async function http<T>(method: string, path: string, body?: unknown): Promise<T> {
  const storeId = useCurrentStore.getState().storeId;
  const send = () =>
    netFetch(`/api${path}`, {
      method,
      credentials: 'include',
      headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...(storeId ? { 'X-Store-Id': String(storeId) } : {}) },
      body: body ? JSON.stringify(body) : undefined,
    });
  let res = await send();
  // 액세스 토큰(30분)이 끝났으면 재발급 후 한 번 더. 재발급도 안 되면 로그아웃 → 가드가 로그인 화면으로 보낸다
  if (res.status === 401) {
    if (await refresh()) res = await send();
    if (res.status === 401) {
      useAuth.getState().setUser(null);
      throw new Error('로그인이 만료되었습니다. 다시 로그인해 주세요.');
    }
  }
  if (!res.ok) {
    const err = await failure(res);
    // 고른 매장이 없어졌다: 선택을 버리고 첫 매장으로 다시 띄운다. 선택이 없으면 헤더도 없어 이 응답이 다시 올 수 없다(반복 없음).
    // 동시에 난 요청들 가운데 처음 하나만 다시 띄운다.
    if (res.status === 404 && storeId && err.message === STORE_GONE && useCurrentStore.getState().storeId === storeId) switchStore(null);
    throw err;
  }
  return res.status === 204 ? (undefined as T) : res.json();
}

export const api = {
  // 파트는 어디서나 시작 시각 순으로 쓴다
  getStore: (): Promise<Store> => http<Store>('GET', '/stores/me').then((s) => ({ ...s, parts: sortParts(s.parts) })),
  updateStore: (s: Store): Promise<Store> => http('PUT', '/stores/me', s),
  /** 알바생 링크를 새로 만든다. 예전 링크는 끊긴다 */
  rotateShareCode: (): Promise<Store> => http('POST', '/stores/me/share-code'),
  /** 내 매장 전부(만든 순서). 고른 매장과 무관하다 */
  listStores: (): Promise<StoreSummary[]> => http('GET', '/stores'),
  /** 기본 설정의 매장을 하나 더 만든다(계정당 5개) */
  addStore: (name: string): Promise<StoreSummary> => http('POST', '/stores', { name }),
  /** 그 매장의 구성원·근무표·템플릿·출퇴근 기록까지 지운다. 마지막 매장은 지울 수 없다 */
  deleteStore: (id: number, password: string): Promise<null> => http('POST', `/stores/${id}/delete`, { password }),

  listStaff: (): Promise<Staff[]> => http('GET', '/staff'),
  saveStaff: (s: Staff): Promise<Staff> =>
    s.id ? http('PUT', `/staff/${s.id}`, s) : http('POST', '/staff', s),
  deleteStaff: (id: number): Promise<null> => http('DELETE', `/staff/${id}`),
  resetPin: (id: number): Promise<null> => http('DELETE', `/staff/${id}/pin`),
  /** 퇴사 처리: 지난 기록은 남기고 오늘 뒤의 근무와 앞으로의 배치에서 뺀다 */
  retireStaff: (id: number): Promise<Staff> => http('POST', `/staff/${id}/retire`),
  restoreStaff: (id: number): Promise<Staff> => http('POST', `/staff/${id}/restore`),

  /** 로그인한 사용자(이메일 인증 여부 포함)를 다시 읽는다 */
  account: (): Promise<User> => http('GET', '/account'),
  /** 이미 인증했으면 서버는 아무것도 보내지 않는다. 1분에 한 번, 하루 5번 */
  resendVerification: (): Promise<null> => http('POST', '/account/verification/resend'),
  /** 성공하면 서버가 쿠키를 지운다. 새 비밀번호로 다시 로그인한다 */
  changePassword: (currentPassword: string, newPassword: string): Promise<null> =>
    http('PUT', '/account/password', { currentPassword, newPassword }),
  /** 탈퇴: 매장·구성원·근무표가 모두 지워진다 */
  deleteAccount: (password: string): Promise<null> => http('POST', '/account/delete', { password }),

  listSchedules: (): Promise<Schedule[]> => http('GET', '/schedules'),
  getSchedule: (id: number): Promise<Schedule> => http('GET', `/schedules/${id}`),
  saveSchedule: (id: number, body: Pick<Schedule, 'shifts' | 'leaves' | 'version'>): Promise<Schedule> =>
    http('PUT', `/schedules/${id}/shifts`, body),
  confirmSchedule: (id: number): Promise<Schedule> =>
    http('POST', `/schedules/${id}/confirm`),
  createSchedule: (periodStart: string, prefillFixed: boolean): Promise<Schedule> =>
    http('POST', '/schedules', { periodStart, prefillFixed }),
  deleteSchedule: (id: number): Promise<null> => http('DELETE', `/schedules/${id}`),
  /** 규칙 생성은 만든 근무표를, AI 생성은 시작했다는 상태를 돌려준다(뒤에서 계속 만든다) */
  generateSchedule: (req: GenerateRequest): Promise<Schedule | Generation> =>
    http('POST', '/schedules/generate', req),
  generation: (): Promise<Generation> => http('GET', '/schedules/generation'),
  dismissGeneration: (): Promise<void> => http('DELETE', '/schedules/generation'),

  /** 알바생이 낸 대타 요청 중 아직 처리하지 않은 것 */
  listCoverRequests: (): Promise<CoverRequest[]> => http('GET', '/cover-requests'),
  /** 그 근무를 staffId 에게 넘긴다. 확정된 근무표가 바뀌고 두 사람에게 변경 내역이 남는다 */
  approveCoverRequest: (id: number, staffId: number): Promise<null> => http('POST', `/cover-requests/${id}/approve`, { staffId }),
  declineCoverRequest: (id: number): Promise<null> => http('POST', `/cover-requests/${id}/decline`),

  /** 확정된 근무표의 달: 오늘까지 근무별 출퇴근 기록과 사람별 합계 */
  getAttendance: (scheduleId: number): Promise<AttendanceMonth> => http('GET', `/attendance?scheduleId=${scheduleId}`),
  /** 오늘 근무의 출퇴근 상태(대시보드) */
  todayAttendance: (): Promise<AttendanceRow[]> => http('GET', '/attendance/today'),
  /** 사장님이 시각을 넣거나 고친다. 기록은 사람·날짜·계획 시작(start)으로 가리킨다. clockOut 은 비워도 된다 */
  saveAttendance: (body: { staffId: number; date: string; start: string; clockIn: string; clockOut: string }): Promise<AttendanceRow> =>
    http('PUT', '/attendance', body),
  deleteAttendance: (id: number): Promise<null> => http('DELETE', `/attendance/${id}`),

  getReport: (id: number): Promise<ScheduleReport> => http('GET', `/schedules/${id}/report`),

  listTemplates: (): Promise<Template[]> => http('GET', '/templates'),
  saveTemplate: (name: string, scheduleId: number, weekStart?: string): Promise<Template> =>
    http('POST', '/templates', { name, scheduleId, weekStart }),
  deleteTemplate: (id: number): Promise<null> => http('DELETE', `/templates/${id}`),
  applyTemplate: (id: number, periodStart: string): Promise<Schedule> =>
    http('POST', `/templates/${id}/apply`, { periodStart }),
  /** 지난달 근무표의 첫 온전한 주를 periodStart 의 달에 반복해 새 작성 중 근무표를 만든다 */
  copyPreviousMonth: (periodStart: string): Promise<Schedule> =>
    http('POST', '/templates/copy-previous-month', { periodStart }),
};

