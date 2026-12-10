import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { auth } from '../api/auth';
import FieldError, { focusFirstError, isEmail } from '../components/FieldError';
import { Mark } from '../components/Icon';
import { Button, Card, Field, inputClass } from '../components/ui';
import { useAuth } from '../store/auth';

/** 로그인·회원가입 한 화면. mode로 나눈다 */
export default function AuthPage({ mode }: { mode: 'login' | 'signup' }) {
  const signup = mode === 'signup';
  const { user, setUser } = useAuth();
  const navigate = useNavigate();
  const qc = useQueryClient();
  // 가드가 넘겨준 원래 가려던 곳
  const from = (useLocation().state as { from?: string } | null)?.from ?? '/';
  // 가입하면 매장 설정 마법사부터
  const to = signup ? '/onboarding' : from;
  const [form, setForm] = useState({ name: '', email: '', password: '', confirm: '' });
  const [agreed, setAgreed] = useState(false);
  // 제출을 한 번 누른 뒤에는 빈 칸의 오류도 보여준다
  const [tried, setTried] = useState(false);
  const set = (k: keyof typeof form) => (e: { target: { value: string } }) => setForm((f) => ({ ...f, [k]: e.target.value }));

  const submit = useMutation({
    mutationFn: () => (signup ? auth.signup(form.name, form.email, form.password) : auth.login(form.email, form.password)),
    onSuccess: (u) => {
      // 이전 계정의 매장·근무표 캐시가 보이지 않게
      qc.clear();
      setUser(u);
      navigate(to, { replace: true });
    },
  });

  if (user) return <Navigate to={to} replace />;
  // 키 순서 = 화면 순서 = 입력칸 name. 제출 때 첫 오류 칸으로 간다
  const errors = {
    name: signup && !form.name.trim() && '이름을 입력하세요.',
    email: !isEmail(form.email) && '이메일 주소를 정확히 입력하세요.',
    password: signup ? form.password.length < 8 && '8자 이상 입력하세요.' : !form.password && '비밀번호를 입력하세요.',
    confirm: signup && form.confirm !== form.password && '비밀번호가 다릅니다.',
    agreed: signup && !agreed && '이용약관과 개인정보 처리방침에 동의해야 가입할 수 있습니다.',
  };
  // 제출 전에는 입력 중인 비밀번호 칸만 미리 알려준다
  const shown: Partial<typeof errors> = tried ? errors : { password: form.password !== '' && signup && errors.password, confirm: form.confirm !== '' && errors.confirm };
  const onSubmit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setTried(true);
    if (focusFirstError(e.currentTarget, errors)) submit.mutate();
  };

  return (
    <main className="grid min-h-screen place-items-center bg-bg px-4 py-10">
      <div className="w-full max-w-sm">
        <div className="mb-6 flex items-center justify-center gap-2.5">
          <Mark size={36} />
          <span className="text-lg font-bold">오토스케줄</span>
        </div>
        <Card className="p-6">
          <h1 className="text-lg font-bold">{signup ? '회원가입' : '로그인'}</h1>
          <p className="mt-1 text-sm text-muted">{signup ? '이메일로 가입하고 매장 근무표를 만들어 보세요.' : '이메일과 비밀번호를 입력하세요.'}</p>
          <form onSubmit={onSubmit} noValidate className="mt-5 space-y-3.5">
            {signup && (
              <Field label="이름">
                <input name="name" className={inputClass} autoComplete="name" aria-invalid={!!shown.name} value={form.name} onChange={set('name')} />
                <FieldError>{shown.name}</FieldError>
              </Field>
            )}
            <Field label="이메일">
              <input name="email" type="email" className={inputClass} autoComplete="email" aria-invalid={!!shown.email} value={form.email} onChange={set('email')} />
              <FieldError>{shown.email}</FieldError>
            </Field>
            <Field label="비밀번호">
              <input name="password" type="password" className={inputClass} autoComplete={signup ? 'new-password' : 'current-password'} aria-invalid={!!shown.password} value={form.password} onChange={set('password')} />
              <FieldError>{shown.password}</FieldError>
            </Field>
            {signup && (
              <Field label="비밀번호 확인">
                <input name="confirm" type="password" className={inputClass} autoComplete="new-password" aria-invalid={!!shown.confirm} value={form.confirm} onChange={set('confirm')} />
                <FieldError>{shown.confirm}</FieldError>
              </Field>
            )}
            {signup && (
              <label className="flex items-start gap-1 text-sm">
                {/* 체크박스는 16px 그대로, 누르는 자리만 24px. 음수 여백으로 예전 위치를 지킨다 */}
                <span className="-mt-0.5 -ml-1 grid size-6 shrink-0 place-items-center">
                  <input name="agreed" type="checkbox" className="size-4 accent-brand" aria-invalid={!!shown.agreed} checked={agreed} onChange={(e) => setAgreed(e.target.checked)} />
                </span>
                <span>
                  <Link to="/terms" target="_blank" className="underline underline-offset-2">
                    이용약관
                  </Link>
                  과{' '}
                  <Link to="/privacy" target="_blank" className="underline underline-offset-2">
                    개인정보 처리방침
                  </Link>
                  에 동의합니다. (필수)
                  <FieldError>{shown.agreed}</FieldError>
                </span>
              </label>
            )}
            {submit.error && (
              <p role="alert" className="text-sm text-danger">
                {submit.error.message}
              </p>
            )}
            <Button type="submit" variant="primary" className="w-full" disabled={submit.isPending}>
              {submit.isPending ? '처리 중…' : signup ? '가입하기' : '로그인'}
            </Button>
          </form>
          {!signup && (
            <Link to="/forgot-password" className="mt-3 block py-1 text-center text-caption text-muted underline underline-offset-2">
              비밀번호를 잊으셨나요?
            </Link>
          )}
        </Card>
        <p className="mt-4 text-center text-sm text-muted">
          {signup ? '이미 계정이 있나요? ' : '처음이신가요? '}
          <Link to={signup ? '/login' : '/signup'} state={{ from }} className="font-medium text-ink underline underline-offset-2">
            {signup ? '로그인' : '회원가입'}
          </Link>
        </p>
      </div>
    </main>
  );
}
