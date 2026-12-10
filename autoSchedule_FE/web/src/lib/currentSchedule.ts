import type { Schedule } from '../types';

type Period = Pick<Schedule, 'periodStart' | 'periodEnd' | 'status'>;

/** 대시보드가 보여줄 근무표: 오늘이 든 달(확정 먼저, 그다음 작성 중) → 가장 가까운 다음 달 → 가장 최근 지난 달. today는 YYYY-MM-DD */
export function currentSchedule<T extends Period>(schedules: T[], today: string): T | undefined {
  const confirmedFirst = (a: T, b: T) => Number(b.status === 'CONFIRMED') - Number(a.status === 'CONFIRMED');
  const pick = (list: T[], order: (a: T, b: T) => number) => [...list].sort((a, b) => order(a, b) || confirmedFirst(a, b))[0];
  return (
    pick(schedules.filter((s) => s.periodStart <= today && today <= s.periodEnd), () => 0) ??
    pick(schedules.filter((s) => s.periodStart > today), (a, b) => a.periodStart.localeCompare(b.periodStart)) ??
    pick(schedules.filter((s) => s.periodEnd < today), (a, b) => b.periodEnd.localeCompare(a.periodEnd))
  );
}
