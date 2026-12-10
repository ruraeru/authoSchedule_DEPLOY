import { useMutation } from '@tanstack/react-query';
import { useRef, useState } from 'react';
import { api } from '../../api';
import { useStores } from '../../api/queries';
import { Button, Card, Field, inputClass } from '../../components/ui';
import { storeLabels } from '../../lib/stores';
import { switchStore } from '../../store/currentStore';
import type { Store } from '../../types';

const MAX_STORES = 5;

/** 매장 추가와 지금 보는 매장의 삭제. 둘 다 끝나면 화면을 다시 띄운다(switchStore). dirty: 같은 화면의 매장 설정에 저장 안 한 변경이 있다 */
export default function StoresCard({ store, dirty }: { store: Store; dirty: boolean }) {
  const { data: stores } = useStores();
  const [name, setName] = useState('');
  const [removing, setRemoving] = useState(false);
  const [password, setPassword] = useState('');
  // 새 매장은 기본 설정으로 만들어지므로 가입 때와 같은 마법사에서 영업시간·파트를 정한다
  // 연달아 두 번 눌러도 한 번만 보낸다: 버튼의 disabled는 다시 그려진 뒤에야 걸린다
  const sending = useRef(false);
  const add = useMutation({ mutationFn: () => api.addStore(name.trim()), onError: () => (sending.current = false), onSuccess: (s) => switchStore(s.id, '/onboarding') });
  const remove = useMutation({ mutationFn: () => api.deleteStore(store.id, password), onSuccess: () => switchStore(null) });
  // 전환 메뉴와 같은 이름(같은 이름이 둘이면 " (2)")
  const label = (stores && storeLabels(stores)[stores.findIndex((s) => s.id === store.id)]) || [store.name, store.branch].filter(Boolean).join(' · ');
  const full = (stores?.length ?? 0) >= MAX_STORES;
  const only = (stores?.length ?? 1) <= 1;

  return (
    <Card className="min-w-0">
      <h2 className="border-b border-line px-6 py-4 font-bold">매장 관리</h2>
      <div className="space-y-6 px-6 py-5 text-sm">
        <form
          className="max-w-sm space-y-3"
          onSubmit={(e) => {
            e.preventDefault();
            // 추가하면 화면이 다시 떠서 위 설정의 저장 안 한 변경이 사라진다
            if (sending.current) return;
            if (name.trim() && !full && (!dirty || window.confirm('저장하지 않은 매장 설정이 있습니다. 매장을 추가하면 그 변경은 사라집니다. 계속할까요?'))) {
              sending.current = true;
              add.mutate();
            }
          }}
        >
          <h3 className="font-medium">매장 추가</h3>
          <p className="text-caption text-muted">
            매장마다 구성원, 근무표, 템플릿, 알바생 링크를 따로 씁니다. 계정당 {MAX_STORES}개까지 만들 수 있어요.
          </p>
          <Field label="새 매장 이름" hint={full ? `매장이 이미 ${MAX_STORES}개입니다.` : undefined}>
            <input className={inputClass} maxLength={100} value={name} onChange={(e) => setName(e.target.value)} disabled={full} />
          </Field>
          {add.error && (
            <p role="alert" className="text-danger">
              {add.error.message}
            </p>
          )}
          <Button type="submit" disabled={!name.trim() || full || add.isPending || add.isSuccess}>
            {add.isPending ? '만드는 중…' : '매장 추가'}
          </Button>
        </form>

        {!only && (
          <div className="max-w-sm space-y-3 border-t border-line pt-5">
            <h3 className="font-medium">이 매장 삭제</h3>
            <p className="text-caption text-muted">{label}의 구성원, 근무표, 템플릿, 출퇴근 기록이 모두 지워지고 되돌릴 수 없습니다. 다른 매장은 그대로입니다.</p>
            {removing ? (
              <form
                className="space-y-3"
                onSubmit={(e) => {
                  e.preventDefault();
                  if (password && !remove.isPending && window.confirm(`정말 ${label} 매장을 삭제할까요? 되돌릴 수 없습니다.`)) remove.mutate();
                }}
              >
                <Field label="비밀번호 확인">
                  <input type="password" autoComplete="current-password" className={inputClass} value={password} onChange={(e) => setPassword(e.target.value)} />
                </Field>
                {remove.error && (
                  <p role="alert" className="text-danger">
                    {remove.error.message}
                  </p>
                )}
                <div className="flex gap-2">
                  <Button type="submit" variant="danger" disabled={!password || remove.isPending || remove.isSuccess}>
                    {remove.isPending ? '지우는 중…' : '이 매장 삭제'}
                  </Button>
                  <Button type="button" variant="ghost" onClick={() => setRemoving(false)}>
                    취소
                  </Button>
                </div>
              </form>
            ) : (
              <Button variant="danger" onClick={() => setRemoving(true)}>
                이 매장 삭제
              </Button>
            )}
          </div>
        )}
      </div>
    </Card>
  );
}
