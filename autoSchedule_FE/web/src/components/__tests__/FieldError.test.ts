import { expect, test, vi } from 'vitest';
import { focusFirstError, isEmail } from '../FieldError';

test('isEmail', () => {
  expect(isEmail(' a@b.kr ')).toBe(true);
  for (const v of ['', '   ', 'a', 'a@b', 'a b@c.kr']) expect(isEmail(v)).toBe(false);
});

test('focusFirstError: 첫 오류 칸으로 가고 false, 오류가 없으면 true', () => {
  const focus = vi.fn();
  const form = { elements: { namedItem: (k: string) => (k === 'email' ? { focus } : null) } } as unknown as HTMLFormElement;
  expect(focusFirstError(form, { name: false, email: '오류', password: '오류' })).toBe(false);
  expect(focus).toHaveBeenCalledOnce();
  expect(focusFirstError(form, { name: false, email: false })).toBe(true);
});
