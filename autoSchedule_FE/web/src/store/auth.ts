// 로그인한 사용자. 새로고침해도 유지
import { create } from 'zustand';
import type { User } from '../types';
import { useCurrentStore } from './currentStore';

const KEY = 'autoschedule-session';

const read = (): User | null => {
  try {
    return JSON.parse(localStorage.getItem(KEY) ?? 'null');
  } catch {
    return null;
  }
};

export const useAuth = create<{ user: User | null; setUser: (u: User | null) => void }>((set, get) => ({
  user: read(),
  setUser: (user) => {
    // 로그인·로그아웃·탈퇴로 사람이 바뀌면 고른 매장을 잊는다(같은 사람의 정보 갱신에는 그대로 둔다)
    if (user?.email !== get().user?.email) useCurrentStore.getState().setStoreId(null);
    try {
      if (user) localStorage.setItem(KEY, JSON.stringify(user));
      else localStorage.removeItem(KEY);
    } catch {
      // 저장 실패해도 이번 탭에선 로그인 상태 유지
    }
    set({ user });
  },
}));
