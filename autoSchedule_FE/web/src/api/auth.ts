// 회원가입·로그인. 서버(/api/auth/*)가 JWT를 HttpOnly 쿠키로 내려준다
import type { User } from '../types';
import { failure, netFetch } from './errors';

async function post(path: string, body: unknown): Promise<User> {
  const res = await netFetch(`/api/auth/${path}`, { method: 'POST', credentials: 'include', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  if (!res.ok) throw await failure(res);
  return res.json();
}

/** 본문 없는 응답(204) */
async function send(path: string, body: unknown): Promise<void> {
  const res = await netFetch(`/api/auth/${path}`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  if (!res.ok) throw await failure(res);
}

export const auth = {
  /** 가입 화면에서 약관·개인정보 처리방침에 동의해야만 부른다 */
  signup: (name: string, email: string, password: string) => post('signup', { name, email, password, agreed: true }),
  requestReset: (email: string) => send('password-reset', { email }),
  confirmReset: (token: string, password: string) => send('password-reset/confirm', { token, password }),
  login: (email: string, password: string) => post('login', { email, password }),
  /** 서버 쿠키(리프레시 토큰)를 지운다. 실패해도 화면은 로그아웃한다 */
  async logout(): Promise<void> {
    await fetch('/api/auth/logout', { method: 'POST', credentials: 'include' }).catch(() => undefined);
  },
};
