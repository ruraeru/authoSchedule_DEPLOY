// REST API (PRD §10). Spring Boot 서버(/api)로 요청한다.
import type { GenerateRequest, Schedule, ScheduleReport, Staff, Store, Template } from '../types';
import { sortParts } from '../lib/rules';
import { useAuth } from '../store/auth';

/** 진행 중인 토큰 재발급. 리프레시 토큰은 쓰면 바뀌므로 동시에 난 401들이 한 번만 재발급하게 공유한다 */
let refreshing: Promise<boolean> | null = null;
const refresh = () =>
  (refreshing ??= fetch('/api/auth/refresh', { method: 'POST', credentials: 'include' })
    .then((r) => r.ok, () => false)
    .finally(() => setTimeout(() => (refreshing = null))));

async function http<T>(method: string, path: string, body?: unknown): Promise<T> {
  const send = () =>
    fetch(`/api${path}`, {
      method,
      credentials: 'include',
      headers: body ? { 'Content-Type': 'application/json' } : undefined,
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
  if (!res.ok) throw new Error((await res.text()) || `${res.status} ${res.statusText}`);
  return res.status === 204 ? (undefined as T) : res.json();
}

export const api = {
  // 파트는 어디서나 시작 시각 순으로 쓴다
  getStore: (): Promise<Store> => http<Store>('GET', '/stores/me').then((s) => ({ ...s, parts: sortParts(s.parts) })),
  updateStore: (s: Store): Promise<Store> => http('PUT', '/stores/me', s),

  listStaff: (): Promise<Staff[]> => http('GET', '/staff'),
  saveStaff: (s: Staff): Promise<Staff> =>
    s.id ? http('PUT', `/staff/${s.id}`, s) : http('POST', '/staff', s),
  deleteStaff: (id: number): Promise<null> => http('DELETE', `/staff/${id}`),

  listSchedules: (): Promise<Schedule[]> => http('GET', '/schedules'),
  getSchedule: (id: number): Promise<Schedule> => http('GET', `/schedules/${id}`),
  saveSchedule: (id: number, body: Pick<Schedule, 'shifts' | 'leaves'>): Promise<Schedule> =>
    http('PUT', `/schedules/${id}/shifts`, body),
  confirmSchedule: (id: number): Promise<Schedule> =>
    http('POST', `/schedules/${id}/confirm`),
  createSchedule: (periodStart: string, prefillFixed: boolean): Promise<Schedule> =>
    http('POST', '/schedules', { periodStart, prefillFixed }),
  deleteSchedule: (id: number): Promise<null> => http('DELETE', `/schedules/${id}`),
  generateSchedule: (req: GenerateRequest): Promise<Schedule> =>
    http('POST', '/schedules/generate', req),

  getReport: (id: number): Promise<ScheduleReport> => http('GET', `/schedules/${id}/report`),

  listTemplates: (): Promise<Template[]> => http('GET', '/templates'),
  saveTemplate: (name: string, scheduleId: number): Promise<Template> =>
    http('POST', '/templates', { name, scheduleId }),
  deleteTemplate: (id: number): Promise<null> => http('DELETE', `/templates/${id}`),
  applyTemplate: (id: number, periodStart: string): Promise<Schedule> =>
    http('POST', `/templates/${id}/apply`, { periodStart }),
};

