import { useQuery } from '@tanstack/react-query';
import { api } from '.';
import { useAuth } from '../store/auth';

// 로그인 가드보다 먼저 불리는 조회(Layout, 매장 설정 마법사)가 로그아웃 상태에서 요청을 보내지 않게 한다
const useSignedIn = () => useAuth((s) => !!s.user);

export const keys = {
  store: ['store'] as const,
  stores: ['stores'] as const,
  staff: ['staff'] as const,
  schedules: ['schedules'] as const,
  generation: ['generation'] as const,
  schedule: (id: number) => ['schedules', id] as const,
  report: (id: number) => ['schedules', id, 'report'] as const,
  templates: ['templates'] as const,
  coverRequests: ['cover-requests'] as const,
  attendance: (scheduleId: number) => ['attendance', scheduleId] as const,
  attendanceToday: ['attendance', 'today'] as const,
};

export const useStore = () => useQuery({ queryKey: keys.store, queryFn: api.getStore, enabled: useSignedIn() });
/** 내 매장 전부. 둘 이상일 때만 전환 메뉴가 보인다 */
export const useStores = () => useQuery({ queryKey: keys.stores, queryFn: api.listStores, enabled: useSignedIn() });
/** 재직 중인 구성원만 */
export const useStaff = () => useQuery({ queryKey: keys.staff, queryFn: api.listStaff, enabled: useSignedIn(), select: (list) => list.filter((s) => !s.retiredAt) });
/** 퇴사자 포함: 구성원 관리와, 지난 근무표에 퇴사자 이름을 보여야 하는 화면 */
export const useAllStaff = () => useQuery({ queryKey: keys.staff, queryFn: api.listStaff });
export const useSchedules = () => useQuery({ queryKey: keys.schedules, queryFn: api.listSchedules });
/** AI 생성 상태. 만드는 동안만 3초마다 다시 묻는다 */
export const useGeneration = () =>
  useQuery({ queryKey: keys.generation, queryFn: api.generation, staleTime: 0, refetchInterval: (q) => (q.state.data?.state === 'RUNNING' ? 3000 : false) });
export const useSchedule = (id: number) => useQuery({ queryKey: keys.schedule(id), queryFn: () => api.getSchedule(id) });
export const useTemplates = () => useQuery({ queryKey: keys.templates, queryFn: api.listTemplates });
export const useCoverRequests = () => useQuery({ queryKey: keys.coverRequests, queryFn: api.listCoverRequests });
export const useAttendance = (scheduleId: number) => useQuery({ queryKey: keys.attendance(scheduleId), queryFn: () => api.getAttendance(scheduleId) });
/** 대시보드를 켜 둔 동안 1분마다 다시 읽는다 */
export const useAttendanceToday = () => useQuery({ queryKey: keys.attendanceToday, queryFn: api.todayAttendance, refetchInterval: 60_000 });
export const useReport = (id: number) => useQuery({ queryKey: keys.report(id), queryFn: () => api.getReport(id) });
