import { describe, expect, it } from 'vitest';
import { errorMessage } from '../errors';

describe('errorMessage', () => {
  it('일반 텍스트는 그대로', () => expect(errorMessage(400, '이메일이 이미 있습니다')).toBe('이메일이 이미 있습니다'));
  it('JSON이면 message', () => expect(errorMessage(409, '{"message":"다른 곳에서 수정됨","status":409}')).toBe('다른 곳에서 수정됨'));
  it('5xx에 쓸 말이 없으면 안내 문구', () => {
    expect(errorMessage(500, '')).toBe('서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.');
    expect(errorMessage(502, '<html>Bad Gateway</html>')).toBe('서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.');
    expect(errorMessage(500, '{"error":"x"}')).toBe('서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.');
  });
  it('429는 서버 문구 또는 기본 문구', () => {
    expect(errorMessage(429, '잠시 후 다시')).toBe('잠시 후 다시');
    expect(errorMessage(429, '')).toBe('요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.');
  });
  it('그 밖의 4xx는 상태 코드를 붙인다', () => expect(errorMessage(404, '')).toBe('요청을 처리하지 못했습니다. (404)'));
});
