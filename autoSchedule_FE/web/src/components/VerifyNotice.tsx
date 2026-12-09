import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { api } from '../api';
import { useAuth } from '../store/auth';

/** 이메일 인증 전인 사장님에게만 보이는 한 줄. 막지는 않고 알리기만 하며, 인증하면 사라진다 */
export default function VerifyNotice() {
  const { user, setUser } = useAuth();
  const qc = useQueryClient();
  // 다른 탭·기기에서 링크를 눌렀을 수 있어 창으로 돌아올 때마다 다시 읽는다. 인증된 계정은 묻지 않는다
  const { data } = useQuery({ queryKey: ['account'], queryFn: api.account, enabled: !!user && !user.emailVerified, staleTime: 0 });
  useEffect(() => {
    if (data && user && data.email === user.email && data.emailVerified !== user.emailVerified) setUser(data);
  }, [data, user, setUser]);
  // 서버가 이미 인증된 계정이라 아무것도 안 보냈을 수도 있으니, 보낸 뒤에도 다시 읽는다
  const resend = useMutation({ mutationFn: api.resendVerification, onSuccess: () => qc.invalidateQueries({ queryKey: ['account'] }) });

  if (user?.emailVerified !== false) return null;
  return (
    <div className="mb-5 flex flex-wrap items-center gap-x-3 gap-y-1 rounded-control border border-line px-3.5 py-2.5 text-caption text-muted">
      <span>
        이메일 인증 전입니다. <span className="text-ink">{user.email}</span> 주소로 보낸 메일의 링크를 눌러 주세요. 주소가 틀리면 비밀번호를 잊었을 때 다시 찾을 수 없습니다.
      </span>
      {resend.isSuccess ? (
        <span role="status" className="text-ink">
          다시 보냈습니다. 메일함과 스팸함을 확인해 주세요.
        </span>
      ) : (
        <button type="button" onClick={() => resend.mutate()} disabled={resend.isPending} className="font-medium text-ink underline underline-offset-2 disabled:opacity-50">
          {resend.isPending ? '보내는 중…' : '인증 메일 다시 보내기'}
        </button>
      )}
      {resend.error && (
        <span role="alert" className="text-danger">
          {resend.error.message}
        </span>
      )}
    </div>
  );
}
