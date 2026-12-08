import type { Issue } from '../types';

/** shiftId → 그 근무의 error 사유들. 블록별 위반 표시용 */
export function errorsByShift(issues: Issue[]): Map<string, string[]> {
  const m = new Map<string, string[]>();
  for (const i of issues) {
    if (i.severity !== 'error' || !i.shiftId) continue;
    m.set(i.shiftId, [...(m.get(i.shiftId) ?? []), i.message]);
  }
  return m;
}
