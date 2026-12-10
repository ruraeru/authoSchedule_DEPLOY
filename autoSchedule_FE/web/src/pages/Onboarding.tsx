// 가입 직후 매장 설정 마법사: 영업시간 → 사업장 규모 → 근무 파트·필요 인원. 건너뛰면 기본값으로 시작한다
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import { Link, Navigate, useNavigate } from 'react-router-dom';
import { api } from '../api';
import { defaultStore } from '../api/defaults';
import { keys, useStaff, useStore } from '../api/queries';
import { Mark } from '../components/Icon';
import { Button, Card, cx, Loading } from '../components/ui';
import { useAuth } from '../store/auth';
import type { Store } from '../types';
import { InfoRows, PartsCard, SizeRows, storeError } from './settings/fields';

const STEPS = ['매장·영업시간', '사업장 규모', '근무 파트·필요 인원'];
const DL = 'grid grid-cols-1 items-center gap-x-4 gap-y-3 px-6 py-5 text-sm sm:grid-cols-[200px_1fr]';

export default function Onboarding() {
  const user = useAuth((s) => s.user);
  const { data: store, error: loadError } = useStore();
  const { data: staff } = useStaff();
  const qc = useQueryClient();
  const navigate = useNavigate();
  const [form, setForm] = useState<Store | null>(null);
  const [step, setStep] = useState(0);
  // 처음 한 번만 채운다. 뒤늦은 재조회가 입력을 덮지 않게
  useEffect(() => setForm((f) => f ?? store ?? null), [store]);

  const save = useMutation({
    mutationFn: (s: Store) => api.updateStore(s),
    onSuccess: (s) => {
      qc.setQueryData(keys.store, s);
      // 다음 할 일은 구성원 등록
      navigate('/staff', { replace: true });
    },
  });

  if (!user) return <Navigate to="/login" replace />;
  if (loadError) return <p className="p-10 text-sm text-danger">매장 정보를 불러오지 못했습니다: {loadError.message}</p>;
  if (!form) return <Loading />;
  const set = (p: Partial<Store>) => setForm({ ...form, ...p });
  const error = storeError(form);
  const last = step === STEPS.length - 1;

  return (
    <main className="min-h-screen bg-bg px-4 py-10">
      <div className="mx-auto w-full max-w-3xl">
        <div className="mb-6 flex items-center gap-2.5">
          <Mark size={36} />
          <div className="min-w-0 flex-1">
            <h1 className="text-lg font-bold">매장 설정</h1>
            <p className="text-sm text-muted">근무표를 만들기 전에 매장 조건을 정합니다. 나중에 매장 설정에서 바꿀 수 있어요.</p>
          </div>
        </div>
        <ol className="mb-4 flex flex-wrap gap-x-5 gap-y-2 text-sm">
          {STEPS.map((s, i) => (
            <li key={s} aria-current={i === step ? 'step' : undefined} className={cx('flex items-center gap-2', i === step ? 'font-medium text-ink' : 'text-muted')}>
              <span className={cx('grid size-6 place-items-center rounded-full text-xs', i === step ? 'bg-ink text-white' : i < step ? 'bg-brand-subtle text-ink' : 'border border-line-strong')}>{i + 1}</span>
              {s}
            </li>
          ))}
        </ol>
        {step === 0 && (
          <Card className="min-w-0">
            <dl className={DL}>
              <InfoRows form={form} set={set} />
            </dl>
          </Card>
        )}
        {step === 1 && (
          <Card className="min-w-0">
            <dl className={DL}>
              <SizeRows form={form} set={set} staffCount={staff?.length ?? 0} />
            </dl>
          </Card>
        )}
        {step === 2 && <PartsCard form={form} set={set} saved={store} />}
        {(error || save.error) && (
          <p role="alert" className="mt-4 rounded-control bg-danger-subtle px-4 py-3 text-sm text-danger">
            {error ?? save.error!.message}
          </p>
        )}
        <div className="mt-5 flex items-center gap-2">
          <Link to="/" className="mr-auto py-0.5 text-sm text-muted underline underline-offset-2 hover:text-ink">
            나중에 설정
          </Link>
          {step > 0 && <Button onClick={() => setStep(step - 1)}>이전</Button>}
          <Button
            variant="primary"
            disabled={!!error || save.isPending}
            onClick={() => (last ? save.mutate({ ...form, name: form.name.trim() || defaultStore.name }) : setStep(step + 1))}
          >
            {!last ? '다음' : save.isPending ? '저장 중…' : '저장하고 시작'}
          </Button>
        </div>
      </div>
    </main>
  );
}
