// 회원가입·로그인. 서버(/api/auth/*)가 JWT를 HttpOnly 쿠키로 내려준다
import type { User } from '../types';
import { failure, netFetch } from './errors';

async function post(path: string, body: unknown): Promise<User> {
  const res = await netFetch(`/api/auth/${path}`, { method: 'POST', credentials: 'include', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  if (!res.ok) throw await failure(res);
  return res.json();
}

export const auth = {
  signup: (name: string, email: string, password: string) => post('signup', { name, email, password }),
  login: (email: string, password: string) => post('login', { email, password }),
  /** 서버 쿠키(리프레시 토큰)를 지운다. 실패해도 화면은 로그아웃한다 */
  async logout(): Promise<void> {
    await fetch('/api/auth/logout', { method: 'POST', credentials: 'include' }).catch(() => undefined);
  },
};
