import type { StoreSummary } from '../types';

/** 매장 전환 메뉴의 이름. 이름·지점이 같은 매장이 있으면 만든 순서(목록 순서)로 둘째부터 " (2)", " (3)"을 붙인다 */
export const storeLabels = (stores: StoreSummary[]): string[] => {
  const seen = new Map<string, number>();
  return stores.map((s) => {
    const label = [s.name, s.branch].filter(Boolean).join(' · ');
    const n = (seen.get(label) ?? 0) + 1;
    seen.set(label, n);
    return n > 1 ? `${label} (${n})` : label;
  });
};
