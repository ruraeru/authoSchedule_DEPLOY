// 비밀번호 재설정: 메일로 링크 받기(/forgot-password) → 링크에서 새 비밀번호 정하기(/reset-password?token=…)
import { useMutation } from '@tanstack/react-query';
import { useState, type FormEvent, type ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { auth } from '../api/auth';
import FieldError, { focusFirstError, isEmail } from '../components/FieldError';
import { Mark } from '../components/Icon';
import { Button, Card, Field, inputClass } from '../components/ui';

export function Shell({ title, children }: { title: string; children: ReactNode }) {
  return (
    <main className="grid min-h-screen place-items-center bg-bg px-4 py-10">
      <div className="w-full max-w-sm">
        <div className="mb-6 flex items-center justify-center gap-2.5">
          <Mark size={36} />
          <span className="text-lg font-bold">오토스케줄</span>
        </div>
        <Card className="p-6">
          <h1 className="text-lg font-bold">{title}</h1>
          {children}
        </Card>
        <p className="mt-4 text-center text-sm text-muted">
          <Link to="/login" className="inline-block py-0.5 font-medium text-ink underline underline-offset-2">
            로그인으로 돌아가기
          </Link>
        </p>
      </div>
    </main>
  );
}

export function ForgotPassword() {
  const [email, setEmail] = useState('');
  const send = useMutation({ mutationFn: () => auth.requestReset(email.trim()) });
  const [tried, setTried] = useState(false);
  const error = tried && !isEmail(email) && '이메일 주소를 정확히 입력하세요.';
  const onSubmit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setTried(true);
    if (focusFirstError(e.currentTarget, { email: !isEmail(email) })) send.mutate();
  };
  return (
    <Shell title="비밀번호 재설정">
      {send.isSuccess ? (
        // 가입 여부를 알려 주지 않으려고, 없는 이메일에도 같은 문구를 보여준다
        <p role="status" className="mt-3 text-sm">
          가입된 이메일이라면 재설정 링크를 보냈습니다. 메일함을 확인해 주세요. 링크는 30분 동안 쓸 수 있습니다. 메일이 오지 않으면 스팸함을 확인하거나 잠시 후 다시 요청해 주세요.
        </p>
      ) : (
        <form onSubmit={onSubmit} noValidate className="mt-5 space-y-3.5">
          <p className="text-sm text-muted">가입한 이메일을 입력하면 비밀번호를 다시 정할 링크를 보내 드립니다.</p>
          <Field label="이메일">
            <input name="email" type="email" autoComplete="email" className={inputClass} aria-invalid={!!error} value={email} onChange={(e) => setEmail(e.target.value)} />
            <FieldError>{error}</FieldError>
          </Field>
          {send.error && (
            <p role="alert" className="text-sm text-danger">
              {send.error.message}
            </p>
          )}
          <Button type="submit" variant="primary" className="w-full" disabled={send.isPending}>
            {send.isPending ? '보내는 중…' : '재설정 링크 받기'}
          </Button>
        </form>
      )}
    </Shell>
  );
}

export function ResetPassword() {
  const token = useSearchParams()[0].get('token') ?? '';
  const [pw, setPw] = useState('');
  const [confirm, setConfirm] = useState('');
  const save = useMutation({ mutationFn: () => auth.confirmReset(token, pw) });
  const [tried, setTried] = useState(false);
  const errors = { pw: pw.length < 8 && '8자 이상 입력하세요.', confirm: confirm !== pw && '비밀번호가 다릅니다.' };
  // 제출 전에는 입력 중인 칸만 미리 알려준다
  const shown = { pw: (tried || pw !== '') && errors.pw, confirm: (tried || confirm !== '') && errors.confirm };
  const onSubmit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setTried(true);
    if (focusFirstError(e.currentTarget, errors)) save.mutate();
  };
  return (
    <Shell title="새 비밀번호 정하기">
      {!token ? (
        <p className="mt-3 text-sm text-danger">링크가 올바르지 않습니다. 메일의 링크를 다시 눌러 주세요.</p>
      ) : save.isSuccess ? (
        <p role="status" className="mt-3 text-sm">
          비밀번호를 바꿨습니다. 새 비밀번호로 로그인해 주세요.
        </p>
      ) : (
        <form onSubmit={onSubmit} noValidate className="mt-5 space-y-3.5">
          <Field label="새 비밀번호">
            <input name="pw" type="password" autoComplete="new-password" className={inputClass} aria-invalid={!!shown.pw} value={pw} onChange={(e) => setPw(e.target.value)} />
            <FieldError>{shown.pw}</FieldError>
          </Field>
          <Field label="새 비밀번호 확인">
            <input name="confirm" type="password" autoComplete="new-password" className={inputClass} aria-invalid={!!shown.confirm} value={confirm} onChange={(e) => setConfirm(e.target.value)} />
            <FieldError>{shown.confirm}</FieldError>
          </Field>
          {save.error && (
            <p role="alert" className="text-sm text-danger">
              {save.error.message}{' '}
              <Link to="/forgot-password" className="underline underline-offset-2">
                다시 요청하기
              </Link>
            </p>
          )}
          <Button type="submit" variant="primary" className="w-full" disabled={save.isPending}>
            {save.isPending ? '바꾸는 중…' : '비밀번호 바꾸기'}
          </Button>
        </form>
      )}
    </Shell>
  );
}
