import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api, STORE_GONE } from '..';
import { auth } from '../auth';
import { portal } from '../portal';
import { useAuth } from '../../store/auth';
import { useCurrentStore } from '../../store/currentStore';

const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } });
const headersOf = (call: unknown[]) => new Headers((call[1] as RequestInit | undefined)?.headers);

let fetchMock: ReturnType<typeof vi.fn>;
let assign: ReturnType<typeof vi.fn>;

beforeEach(() => {
  fetchMock = vi.fn().mockImplementation(async () => json([]));
  assign = vi.fn();
  vi.stubGlobal('fetch', fetchMock);
  vi.stubGlobal('location', { assign });
  useCurrentStore.setState({ storeId: null });
});
afterEach(() => vi.unstubAllGlobals());

describe('X-Store-Id', () => {
  it('매장을 고르지 않았으면 헤더가 없다(매장이 하나인 계정)', async () => {
    await api.listStaff();
    expect(fetchMock.mock.calls[0][0]).toBe('/api/staff');
    expect(headersOf(fetchMock.mock.calls[0]).has('X-Store-Id')).toBe(false);
  });

  it('고른 매장이 있으면 사장님 요청마다 헤더가 붙는다(본문이 있는 요청도)', async () => {
    useCurrentStore.getState().setStoreId(8);
    await api.listStaff();
    await api.createSchedule('2026-12-01', false);
    expect(fetchMock).toHaveBeenCalledTimes(2);
    for (const call of fetchMock.mock.calls) expect(headersOf(call).get('X-Store-Id')).toBe('8');
    expect(headersOf(fetchMock.mock.calls[1]).get('Content-Type')).toBe('application/json');
  });

  it('로그인·로그아웃·알바생 링크 요청에는 붙지 않는다', async () => {
    useCurrentStore.getState().setStoreId(8);
    await auth.login('a@example.com', 'password1');
    await auth.logout();
    await portal.entry('code').catch(() => undefined);
    const calls = fetchMock.mock.calls.filter((c) => /^\/api\/(auth|public)\//.test(String(c[0])));
    expect(calls.length).toBe(3);
    for (const call of calls) expect(headersOf(call).has('X-Store-Id')).toBe(false);
  });

  it('401 뒤 토큰 재발급 요청에는 없고, 다시 보낸 요청에는 있다', async () => {
    useCurrentStore.getState().setStoreId(8);
    fetchMock
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response(null, { status: 200 }))
      .mockResolvedValueOnce(json([]));
    await api.listStaff();
    expect(fetchMock.mock.calls.map((c) => c[0])).toEqual(['/api/staff', '/api/auth/refresh', '/api/staff']);
    expect(headersOf(fetchMock.mock.calls[0]).get('X-Store-Id')).toBe('8');
    expect(headersOf(fetchMock.mock.calls[1]).has('X-Store-Id')).toBe(false);
    expect(headersOf(fetchMock.mock.calls[2]).get('X-Store-Id')).toBe('8');
  });
});

describe('고른 매장이 없어졌을 때', () => {
  const gone = () => new Response(STORE_GONE, { status: 404 });

  it('선택을 버리고 한 번만 다시 띄운다. 그 뒤 요청은 헤더 없이 나가므로 반복되지 않는다', async () => {
    useCurrentStore.getState().setStoreId(8);
    fetchMock.mockImplementation(async (_url: string, init?: RequestInit) => (new Headers(init?.headers).has('X-Store-Id') ? gone() : json([])));

    // 화면이 동시에 부르는 요청 셋이 모두 404
    const results = await Promise.allSettled([api.listStaff(), api.listSchedules(), api.listTemplates()]);
    expect(results.every((r) => r.status === 'rejected')).toBe(true);
    expect(useCurrentStore.getState().storeId).toBeNull();
    expect(assign).toHaveBeenCalledTimes(1);
    expect(assign).toHaveBeenCalledWith('/');

    await expect(api.listStaff()).resolves.toEqual([]);
    expect(headersOf(fetchMock.mock.calls.at(-1)!).has('X-Store-Id')).toBe(false);
    expect(assign).toHaveBeenCalledTimes(1);
  });

  it('다른 404(없는 근무표)는 선택을 건드리지 않는다', async () => {
    useCurrentStore.getState().setStoreId(8);
    fetchMock.mockImplementation(async () => new Response('근무표를 찾을 수 없습니다.', { status: 404 }));
    await expect(api.getSchedule(1)).rejects.toThrow('근무표를 찾을 수 없습니다.');
    expect(useCurrentStore.getState().storeId).toBe(8);
    expect(assign).not.toHaveBeenCalled();
  });

  it('매장을 고르지 않은 요청의 404는 그 문장이어도 다시 띄우지 않는다', async () => {
    fetchMock.mockImplementation(async () => gone());
    await expect(api.listStaff()).rejects.toThrow(STORE_GONE);
    expect(assign).not.toHaveBeenCalled();
  });
});

describe('사람이 바뀌면 고른 매장을 잊는다', () => {
  const me = { name: '사장님', email: 'a@example.com' };

  it('로그아웃·다른 계정 로그인은 지우고, 같은 사람의 정보 갱신은 그대로 둔다', () => {
    useAuth.setState({ user: me });
    useCurrentStore.getState().setStoreId(8);
    useAuth.getState().setUser({ ...me, emailVerified: true });
    expect(useCurrentStore.getState().storeId).toBe(8);

    useAuth.getState().setUser(null);
    expect(useCurrentStore.getState().storeId).toBeNull();

    useAuth.getState().setUser(me);
    useCurrentStore.getState().setStoreId(8);
    useAuth.getState().setUser({ name: '다른 사장님', email: 'b@example.com' });
    expect(useCurrentStore.getState().storeId).toBeNull();
  });
});
