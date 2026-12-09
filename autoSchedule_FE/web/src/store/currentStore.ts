// 지금 보는 매장(매장이 여러 개인 계정). null이면 서버가 첫 매장을 고른다: 매장이 하나인 계정은 늘 null이다.
// 탭마다 메모리 값으로 요청하므로 두 탭이 서로 다른 매장을 볼 수 있다(localStorage는 새로 연 탭의 시작값일 뿐이다).
import { create } from 'zustand';

const KEY = 'autoschedule-store';

const valid = (n: number) => (Number.isInteger(n) && n > 0 ? n : null);

// 매장 전환은 새로 뜨는 화면의 주소(?store=번호)로 넘어온다: 여기서 받아 저장하고 주소에서 지운다
const fromUrl = () => {
  const url = new URL(location.href);
  const raw = url.searchParams.get('store');
  if (raw === null) return;
  const id = valid(Number(raw));
  if (id) localStorage.setItem(KEY, String(id));
  else localStorage.removeItem(KEY);
  url.searchParams.delete('store');
  history.replaceState(history.state, '', url.pathname + url.search + url.hash);
};

const read = (): number | null => {
  try {
    fromUrl();
    const n = Number(localStorage.getItem(KEY));
    return Number.isInteger(n) && n > 0 ? n : null;
  } catch {
    return null;
  }
};

export const useCurrentStore = create<{ storeId: number | null; setStoreId: (id: number | null) => void }>((set) => ({
  storeId: read(),
  setStoreId: (storeId) => {
    try {
      if (storeId) localStorage.setItem(KEY, String(storeId));
      else localStorage.removeItem(KEY);
    } catch {
      // 저장 실패해도 이번 탭에선 그 매장을 본다
    }
    set({ storeId });
  },
}));

/**
 * 매장을 바꾸고(null = 첫 매장) 화면을 처음부터 다시 띄운다. 기본은 대시보드다: 예전 매장의 근무표 주소는 404가 된다.
 * 다시 띄우면 react-query 캐시와 편집 중이던 근무표(store/editor) 같은 예전 매장의 메모리 상태가 한 번에 사라진다.
 * 다른 매장으로 갈 때는 번호를 주소에 실어 보내고 이 탭의 값은 그대로 둔다: 저장 안 한 근무표 때문에 뜬 "나가시겠습니까?"에서
 * 머무르기를 고르면 이 탭은 계속 예전 매장으로 요청해야 한다(미리 바꾸면 예전 화면의 저장이 새 매장으로 간다).
 * null(매장이 지워졌다)은 지킬 화면이 없으니 바로 비운다.
 */
export function switchStore(id: number | null, to = '/') {
  if (id === null) useCurrentStore.getState().setStoreId(null);
  location.assign(id === null ? to : `${to}?store=${id}`);
}
