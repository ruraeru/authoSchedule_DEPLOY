// 이메일 인증: 가입 때 받은 메일의 링크(/verify-email?token=…)가 여는 화면. 열리면 토큰을 한 번 보낸다
import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api } from '../api';
import { auth } from '../api/auth';
import { useAuth } from '../store/auth';
import { Shell } from './Reset';

export default function VerifyEmail() {
  const token = useSearchParams()[0].get('token') ?? '';
  const { user, setUser } = useAuth();
  // null = 확인 중, '' = 성공, 그 밖 = 실패 문구
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!token) return;
    let live = true;
    auth
      .verifyEmail(token)
      .then(
        () => '',
        (e: Error) => e.message,
      )
      .then(async (message) => {
        // 이 브라우저에 로그인해 있으면 인증 여부를 다시 읽어 안내 줄을 없앤다. 이미 쓴 링크를 다시 눌렀을 때도 인증된 계정이면 실패로 보이지 않는다
        if (useAuth.getState().user) await api.account().then(setUser, () => undefined);
        if (live) setError(message);
      });
    return () => {
      live = false;
    };
  }, [token, setUser]);

  const home = (
    <Link to={user ? '/' : '/login'} className="font-medium text-ink underline underline-offset-2">
      {user ? '오토스케줄로 가기' : '로그인하기'}
    </Link>
  );
  return (
    <Shell title="이메일 인증">
      {!token ? (
        <p className="mt-3 text-sm text-danger">링크가 올바르지 않습니다. 메일의 링크를 다시 눌러 주세요.</p>
      ) : error === null ? (
        <p role="status" className="mt-3 text-sm text-muted">
          확인하는 중…
        </p>
      ) : error === '' ? (
        <p role="status" className="mt-3 text-sm">
          이메일 인증을 마쳤습니다. {home}
        </p>
      ) : user?.emailVerified ? (
        <p role="status" className="mt-3 text-sm">
          {user.email} 계정은 이미 이메일 인증을 마쳤습니다. {home}
        </p>
      ) : (
        <p role="alert" className="mt-3 text-sm">
          {error}
        </p>
      )}
    </Shell>
  );
}
