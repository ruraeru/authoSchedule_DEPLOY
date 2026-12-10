import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { api } from '../api';
import { keys, useStaff, useStore } from '../api/queries';
import PageHeader from '../components/PageHeader';
import { Button, Card, QueryState } from '../components/ui';
import type { Store } from '../types';
import AccountCard from './settings/AccountCard';
import StoresCard from './settings/StoresCard';
import { InfoRows, PartsCard, SizeRows, storeError } from './settings/fields';

export default function Settings() {
  const storeQ = useStore();
  const staffQ = useStaff();
  const [store, staff] = [storeQ.data, staffQ.data];
  const qc = useQueryClient();
  const [form, setForm] = useState<Store | null>(null);
  useEffect(() => setForm(store ?? null), [store]);

  // 연달아 두 번 눌러도 한 번만 보낸다: 버튼의 disabled는 다시 그려진 뒤에야 걸린다
  const sending = useRef(false);
  const save = useMutation({
    mutationFn: (s: Store) => api.updateStore(s),
    onSuccess: (s) => {
      qc.setQueryData(keys.store, s);
      qc.invalidateQueries({ queryKey: keys.stores }); // 전환 메뉴의 이름
      // 지운 파트는 구성원·근무표에서도 정리되므로 다시 불러온다
      qc.invalidateQueries({ queryKey: keys.staff });
      qc.invalidateQueries({ queryKey: keys.schedules });
      qc.invalidateQueries({ queryKey: keys.templates });
    },
  });

  if (!store || !form) return <QueryState queries={[storeQ]} />;
  const set = (p: Partial<Store>) => setForm({ ...form, ...p });
  const error = form.name.trim() ? storeError(form) : '매장 이름을 입력하세요.';
  const dirty = JSON.stringify(form) !== JSON.stringify(store);

  return (
    <div className="space-y-5">
      <PageHeader
        title="매장 설정"
        sub={[store.name, store.branch].filter(Boolean).join(' ')}
        actions={
          <>
            <Button onClick={() => setForm(store)} disabled={!dirty || save.isPending}>
              되돌리기
            </Button>
            <Button
              variant="primary"
              onClick={() => {
                if (error || sending.current) return;
                sending.current = true;
                save.mutate({ ...form, name: form.name.trim() }, { onSettled: () => (sending.current = false) });
              }}
              disabled={!dirty || !!error || save.isPending}
            >
              {save.isPending ? '저장 중…' : '저장'}
            </Button>
          </>
        }
      />
      {(error || save.error) && <p className="rounded-control bg-danger-subtle px-4 py-3 text-sm text-danger">{error ?? save.error!.message}</p>}
      <Card className="min-w-0">
        <h2 className="border-b border-line px-6 py-4 font-bold">기본 정보</h2>
        <dl className="grid grid-cols-1 items-center gap-x-4 gap-y-3 px-6 py-5 text-sm sm:grid-cols-[200px_1fr]">
          <InfoRows form={form} set={set} />
          <SizeRows form={form} set={set} staffCount={staff?.length ?? 0} />
          <dt className="text-muted">최저시급</dt>
          <dd>{store.minimumWage.toLocaleString()}원 (2026년)</dd>
        </dl>
      </Card>
      <PartsCard form={form} set={set} saved={store} />
      <StoresCard store={store} dirty={dirty} />
      <AccountCard />
    </div>
  );
}
