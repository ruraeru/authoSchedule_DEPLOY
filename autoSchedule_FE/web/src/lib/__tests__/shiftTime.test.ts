import { describe, expect, it } from 'vitest';
import { rangeText } from '../shiftTime';

describe('rangeText', () => {
  it('자정을 넘긴 끝은 다음날 시각으로 쓴다', () => {
    expect(rangeText('22:00', '26:00')).toBe('22:00–다음날 02:00');
    expect(rangeText('18:30', '24:30')).toBe('18:30–다음날 00:30');
  });

  it('자정까지는 그대로다', () => {
    expect(rangeText('08:00', '12:00')).toBe('08:00–12:00');
    expect(rangeText('17:00', '24:00')).toBe('17:00–24:00');
  });
});
