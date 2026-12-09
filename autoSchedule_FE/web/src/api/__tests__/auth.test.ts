import { afterEach, describe, expect, it, vi } from 'vitest';
import { auth } from '../auth';

afterEach(() => vi.unstubAllGlobals());

describe('auth.verifyEmail', () => {
  it('같은 토큰은 한 번만 보내고, 두 번째 호출도 첫 결과를 받는다', async () => {
    // 토큰은 한 번 쓰면 끝이라 두 번째 요청은 서버에서 400이 된다
    const fetchMock = vi.fn().mockResolvedValueOnce(new Response(null, { status: 204 })).mockResolvedValue(new Response('이미 사용되었습니다', { status: 400 }));
    vi.stubGlobal('fetch', fetchMock);
    await expect(Promise.all([auth.verifyEmail('t1'), auth.verifyEmail('t1')])).resolves.toEqual([undefined, undefined]);
    await expect(auth.verifyEmail('t1')).resolves.toBeUndefined();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock.mock.calls[0][0]).toBe('/api/auth/verify-email');
    expect(JSON.parse(fetchMock.mock.calls[0][1].body)).toEqual({ token: 't1' });
  });

  it('서버가 거절하면 그 문구로 실패한다', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('링크가 만료되었습니다', { status: 400 })));
    await expect(auth.verifyEmail('t2')).rejects.toThrow('링크가 만료되었습니다');
  });
});
