import { describe, expect, it } from 'vitest';
import type { Issue } from '../../types';
import { errorsByShift } from '../issues';

const issue = (o: Partial<Issue>): Issue => ({ ruleId: 'R', severity: 'error', message: 'm', ...o });

describe('errorsByShift', () => {
  it('빈 목록이면 빈 맵', () => expect(errorsByShift([]).size).toBe(0));
  it('같은 근무의 error 사유를 모은다', () => {
    const m = errorsByShift([issue({ shiftId: 'a', message: 'x' }), issue({ shiftId: 'a', message: 'y' }), issue({ shiftId: 'b', message: 'z' })]);
    expect(m.get('a')).toEqual(['x', 'y']);
    expect(m.get('b')).toEqual(['z']);
  });
  it('error가 아니거나 shiftId 없는 항목은 무시', () => {
    const m = errorsByShift([issue({ shiftId: 'a', severity: 'warning' }), issue({ shiftId: 'a', severity: 'info' as never }), issue({})]);
    expect(m.size).toBe(0);
  });
});
