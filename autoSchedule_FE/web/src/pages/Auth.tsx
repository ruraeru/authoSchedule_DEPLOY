import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { auth } from '../api/auth';
import { Mark } from '../components/Icon';
import { Button, Card, cx, Field, inputClass } from '../components/ui';
import { useAuth } from '../store/auth';

// 히어로 장식: 브랜드 색 점(sticky-note dots)
const DOTS = [
  'left-[12%] top-[18%] rotate-12 bg-[#ff64c8]',
  'left-[22%] bottom-[20%] -rotate-6 bg-[#f5d75e]',
  'right-[14%] top-[26%] -rotate-12 bg-[#2a9d99]',
  'right-[24%] bottom-[14%] rotate-6 bg-[#dd5b00]',
  'left-[40%] top-[8%] rotate-45 bg-brand',
];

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
  const mismatch = signup && form.confirm !== '' && form.confirm !== form.password;
  const short = signup && form.password !== '' && form.password.length < 8;
  const ready = form.email.trim() && form.password && (!signup || (form.name.trim() && form.password.length >= 8 && form.password === form.confirm));
  const onSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (ready) submit.mutate();
  };

  return (
    // hero-band-dark: 네이비 띠 위에 흰 카드를 띄운다. 색 점은 장식이라 보조기기에서 숨긴다
    <div className="relative grid min-h-screen place-items-center overflow-hidden bg-navy px-4 py-12">
      <div aria-hidden className="pointer-events-none absolute inset-0 hidden sm:block">
        {DOTS.map((d) => (
          <span key={d} className={cx('absolute size-5 rounded-md', d)} />
        ))}
      </div>
      <div className="relative w-full max-w-sm">
        <div className="mb-8 text-center text-white">
          <div className="mb-5 flex items-center justify-center gap-2.5">
            <Mark size={32} onDark />
            <span className="font-semibold">오토스케줄</span>
          </div>
          <p className="text-title font-semibold">근무표는 AI에게 맡기세요</p>
          <p className="mt-2 text-sm text-on-navy-muted">조건만 고르면 한 달 근무표와 인건비를 바로 확인합니다.</p>
        </div>
        <Card className="p-6 shadow-mockup">
          <h1 className="text-lg font-semibold">{signup ? '회원가입' : '로그인'}</h1>
          <p className="mt-1 text-sm text-muted">{signup ? '이메일로 가입하고 매장 근무표를 만들어 보세요.' : '이메일과 비밀번호를 입력하세요.'}</p>
          <form onSubmit={onSubmit} className="mt-5 space-y-3.5">
            {signup && (
              <Field label="이름">
                <input className={inputClass} autoComplete="name" value={form.name} onChange={set('name')} />
              </Field>
            )}
            <Field label="이메일">
              <input type="email" className={inputClass} autoComplete="email" value={form.email} onChange={set('email')} />
            </Field>
            <Field label="비밀번호" hint={short ? '8자 이상 입력하세요.' : undefined}>
              <input type="password" className={inputClass} autoComplete={signup ? 'new-password' : 'current-password'} value={form.password} onChange={set('password')} />
            </Field>
            {signup && (
              <Field label="비밀번호 확인" hint={mismatch ? '비밀번호가 다릅니다.' : undefined}>
                <input type="password" className={inputClass} autoComplete="new-password" value={form.confirm} onChange={set('confirm')} />
              </Field>
            )}
            {submit.error && (
              <p role="alert" className="text-sm text-danger">
                {submit.error.message}
              </p>
            )}
            <Button type="submit" variant="primary" className="w-full" disabled={!ready || submit.isPending}>
              {submit.isPending ? '처리 중…' : signup ? '가입하기' : '로그인'}
            </Button>
          </form>
        </Card>
        <p className="mt-5 text-center text-sm text-on-navy-muted">
          {signup ? '이미 계정이 있나요? ' : '처음이신가요? '}
          <Link to={signup ? '/login' : '/signup'} state={{ from }} className="font-medium text-white underline underline-offset-2">
            {signup ? '로그인' : '회원가입'}
          </Link>
        </p>
      </div>
    </div>
  );
}
