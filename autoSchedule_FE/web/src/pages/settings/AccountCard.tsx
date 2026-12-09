import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../../api';
import { Button, Card, Field, inputClass } from '../../components/ui';
import { useAuth } from '../../store/auth';

/** 계정: 비밀번호 변경, 약관, 탈퇴 */
export default function AccountCard() {
  const { user, setUser } = useAuth();
  const qc = useQueryClient();
  const [pw, setPw] = useState({ current: '', next: '', confirm: '' });
  const [leaving, setLeaving] = useState(false);
  const [leavePw, setLeavePw] = useState('');
  // 둘 다 서버가 쿠키를 지운다. 화면도 로그아웃시키면 가드가 로그인 화면으로 보낸다
  const signOut = () => {
    qc.clear();
    setUser(null);
  };
  const change = useMutation({
    mutationFn: () => api.changePassword(pw.current, pw.next),
    onSuccess: () => {
      window.alert('비밀번호를 바꿨습니다. 새 비밀번호로 다시 로그인해 주세요.');
      signOut();
    },
  });
  const leave = useMutation({ mutationFn: () => api.deleteAccount(leavePw), onSuccess: signOut });
  const mismatch = pw.confirm !== '' && pw.confirm !== pw.next;
  const ready = pw.current && pw.next.length >= 8 && pw.next === pw.confirm;
  const set = (k: keyof typeof pw) => (e: { target: { value: string } }) => setPw((f) => ({ ...f, [k]: e.target.value }));
  const onChange = (e: FormEvent) => {
    e.preventDefault();
    if (ready) change.mutate();
  };

  return (
    <Card className="min-w-0">
      <h2 className="border-b border-line px-6 py-4 font-bold">계정</h2>
      <div className="space-y-6 px-6 py-5 text-sm">
        <p className="text-muted">
          {user?.email}
          {user?.emailVerified === true && ' · 이메일 인증됨'}
          {user?.emailVerified === false && ' · 이메일 인증 전'}
        </p>
        <form onSubmit={onChange} className="max-w-sm space-y-3">
          <h3 className="font-medium">비밀번호 변경</h3>
          <Field label="현재 비밀번호">
            <input type="password" autoComplete="current-password" className={inputClass} value={pw.current} onChange={set('current')} />
          </Field>
          <Field label="새 비밀번호" hint={pw.next !== '' && pw.next.length < 8 ? '8자 이상 입력하세요.' : undefined}>
            <input type="password" autoComplete="new-password" className={inputClass} value={pw.next} onChange={set('next')} />
          </Field>
          <Field label="새 비밀번호 확인" hint={mismatch ? '비밀번호가 다릅니다.' : undefined}>
            <input type="password" autoComplete="new-password" className={inputClass} value={pw.confirm} onChange={set('confirm')} />
          </Field>
          {change.error && (
            <p role="alert" className="text-danger">
              {change.error.message}
            </p>
          )}
          <Button type="submit" disabled={!ready || change.isPending}>
            {change.isPending ? '바꾸는 중…' : '비밀번호 변경'}
          </Button>
          <p className="text-caption text-muted">바꾸면 모든 기기에서 로그아웃됩니다.</p>
        </form>

        <p className="text-caption text-muted">
          <Link to="/terms" className="underline underline-offset-2">
            이용약관
          </Link>
          {' · '}
          <Link to="/privacy" className="underline underline-offset-2">
            개인정보 처리방침
          </Link>
        </p>

        <div className="max-w-sm space-y-3 border-t border-line pt-5">
          <h3 className="font-medium">회원 탈퇴</h3>
          <p className="text-caption text-muted">매장, 구성원, 근무표, 템플릿이 모두 지워지고 되돌릴 수 없습니다. 알바생 링크도 더 이상 열리지 않습니다.</p>
          {leaving ? (
            <form
              className="space-y-3"
              onSubmit={(e) => {
                e.preventDefault();
                if (leavePw && window.confirm('정말 탈퇴할까요? 모든 데이터가 지워지고 되돌릴 수 없습니다.')) leave.mutate();
              }}
            >
              <Field label="비밀번호 확인">
                <input type="password" autoComplete="current-password" className={inputClass} value={leavePw} onChange={(e) => setLeavePw(e.target.value)} />
              </Field>
              {leave.error && (
                <p role="alert" className="text-danger">
                  {leave.error.message}
                </p>
              )}
              <div className="flex gap-2">
                <Button type="submit" variant="danger" disabled={!leavePw || leave.isPending}>
                  {leave.isPending ? '지우는 중…' : '탈퇴하고 모두 삭제'}
                </Button>
                <Button type="button" variant="ghost" onClick={() => setLeaving(false)}>
                  취소
                </Button>
              </div>
            </form>
          ) : (
            <Button variant="danger" onClick={() => setLeaving(true)}>
              회원 탈퇴
            </Button>
          )}
        </div>
      </div>
    </Card>
  );
}
