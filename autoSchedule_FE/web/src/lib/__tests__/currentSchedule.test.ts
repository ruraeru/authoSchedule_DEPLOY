import { describe, expect, it } from 'vitest';
import { currentSchedule } from '../currentSchedule';

const s = (id: number, month: string, status: 'DRAFT' | 'CONFIRMED' = 'DRAFT') => {
  const [y, m] = month.split('-').map(Number);
  return { id, periodStart: `${month}-01`, periodEnd: `${month}-${new Date(y, m, 0).getDate()}`, status };
};
const pick = (list: ReturnType<typeof s>[], today: string) => currentSchedule(list, today)?.id;

describe('currentSchedule', () => {
  it('앞날의 작성 중 근무표가 더 새것이어도 오늘이 든 달의 근무표를 고른다', () => {
    expect(pick([s(2, '2027-03'), s(1, '2026-12', 'CONFIRMED')], '2026-12-10')).toBe(1);
  });

  it('오늘이 든 달에 여러 개면 확정된 것이 먼저고, 없으면 목록에서 앞선 작성 중이다', () => {
    expect(pick([s(3, '2026-12'), s(2, '2026-12', 'CONFIRMED'), s(1, '2026-12')], '2026-12-31')).toBe(2);
    expect(pick([s(3, '2026-12'), s(1, '2026-12')], '2026-12-01')).toBe(3);
  });

  it('이번 달이 없으면 가장 가까운 다음 달, 그것도 없으면 가장 최근 지난 달이다', () => {
    expect(pick([s(4, '2027-03'), s(3, '2027-01'), s(2, '2026-11'), s(1, '2026-10')], '2026-12-10')).toBe(3);
    expect(pick([s(2, '2026-11'), s(1, '2026-10'), s(3, '2026-09')], '2026-12-10')).toBe(2);
  });

  it('근무표가 없으면 undefined', () => {
    expect(pick([], '2026-12-10')).toBeUndefined();
  });
});
