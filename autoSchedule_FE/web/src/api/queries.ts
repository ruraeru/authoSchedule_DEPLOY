import { useQuery } from '@tanstack/react-query';
import { api } from '.';

export const keys = {
  store: ['store'] as const,
  staff: ['staff'] as const,
  schedules: ['schedules'] as const,
  schedule: (id: number) => ['schedules', id] as const,
  report: (id: number) => ['schedules', id, 'report'] as const,
  templates: ['templates'] as const,
  coverRequests: ['cover-requests'] as const,
};

export const useStore = () => useQuery({ queryKey: keys.store, queryFn: api.getStore });
/** 재직 중인 구성원만 */
export const useStaff = () => useQuery({ queryKey: keys.staff, queryFn: api.listStaff, select: (list) => list.filter((s) => !s.retiredAt) });
/** 퇴사자 포함: 구성원 관리와, 지난 근무표에 퇴사자 이름을 보여야 하는 화면 */
export const useAllStaff = () => useQuery({ queryKey: keys.staff, queryFn: api.listStaff });
export const useSchedules = () => useQuery({ queryKey: keys.schedules, queryFn: api.listSchedules });
export const useSchedule = (id: number) => useQuery({ queryKey: keys.schedule(id), queryFn: () => api.getSchedule(id) });
export const useTemplates = () => useQuery({ queryKey: keys.templates, queryFn: api.listTemplates });
export const useCoverRequests = () => useQuery({ queryKey: keys.coverRequests, queryFn: api.listCoverRequests });
export const useReport = (id: number) => useQuery({ queryKey: keys.report(id), queryFn: () => api.getReport(id) });
