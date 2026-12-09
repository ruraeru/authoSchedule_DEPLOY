import { describe, expect, it } from 'vitest';
import { storeLabels } from '../stores';

describe('storeLabels', () => {
  it('이름과 지점이 같은 매장만 만든 순서로 번호를 붙인다', () => {
    expect(
      storeLabels([
        { id: 1, name: '카페', branch: '성수점' },
        { id: 2, name: '카페', branch: '' },
        { id: 5, name: '카페', branch: '성수점' },
        { id: 7, name: '카페', branch: '' },
        { id: 9, name: '카페', branch: '성수점' },
      ]),
    ).toEqual(['카페 · 성수점', '카페', '카페 · 성수점 (2)', '카페 (2)', '카페 · 성수점 (3)']);
  });

  it('겹치지 않으면 그대로다', () => {
    expect(storeLabels([{ id: 1, name: '카페', branch: '성수점' }, { id: 2, name: '카페', branch: '합정점' }])).toEqual(['카페 · 성수점', '카페 · 합정점']);
  });
});
