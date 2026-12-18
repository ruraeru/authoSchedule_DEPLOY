import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { api } from '../api';
import { keys } from '../api/queries';
import type { CoverRequest } from '../types';
import { Button, Card } from './ui';

/** 대시보드: 알바생이 낸 대타 요청. 넘길 사람을 고르면 확정된 근무표가 바뀌고, 거절하면 그대로다. 없으면 그리지 않는다 */
export default function CoverRequests({ requests }: { requests: CoverRequest[] }) {
  const qc = useQueryClient();
  // 넘길 사람을 고르는 중인 요청
  const [picking, setPicking] = useState<number | null>(null);
  // 실패해도 다시 불러온다: 그 사이 근무가 바뀐 요청은 서버가 닫는다
  const reload = () => {
    qc.invalidateQueries({ queryKey: keys.coverRequests });
    qc.invalidateQueries({ queryKey: keys.schedules });
  };
  const approve = useMutation({ mutationFn: (v: { id: number; staffId: number }) => api.approveCoverRequest(v.id, v.staffId), onSuccess: () => setPicking(null), onSettled: reload });
  const decline = useMutation({ mutationFn: api.declineCoverRequest, onSettled: reload });
  const busy = approve.isPending || decline.isPending;
  const error = approve.error ?? decline.error;
  if (!requests.length) return null;

  return (
    <Card>
      <div className="flex items-center justify-between gap-3 border-b border-line px-6 py-4">
        <h2 className="shrink-0 font-bold">대타 요청</h2>
        <span className="text-right text-xs text-muted">{requests.length}건 · 넘기면 두 사람의 알바생 링크에 변경 내역이 뜹니다</span>
      </div>
      {error && (
        <p role="alert" className="px-6 pt-3 text-sm text-danger">
          {error.message}
        </p>
      )}
      <ul className="divide-y divide-line">
        {requests.map((r) => {
          const free = r.candidates.filter((c) => !c.blocked);
          const blocked = r.candidates.filter((c) => c.blocked);
          return (
            <li key={r.id} className="px-6 py-4">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="min-w-0">
                  <div className="text-sm">
                    <b>{r.staffName}</b> <span className="tabular-nums">{r.summary}</span>
                  </div>
                  {r.reason && <p className="text-xs text-muted">사유: {r.reason}</p>}
                </div>
                <div className="flex gap-2">
                  <Button
                    size="sm"
                    aria-expanded={picking === r.id}
                    onClick={() => {
                      approve.reset();
                      decline.reset();
                      setPicking(picking === r.id ? null : r.id);
                    }}
                  >
                    넘기기
                  </Button>
                  <Button size="sm" variant="ghost" disabled={busy} onClick={() => window.confirm(`${r.staffName}님의 대타 요청을 거절할까요? 근무는 그대로 남습니다.`) && decline.mutate(r.id)}>
                    거절
                  </Button>
                </div>
              </div>
              {picking === r.id && (
                <div className="mt-3 space-y-2">
                  {free.length > 0 ? (
                    <>
                      <p className="text-xs text-muted">누구에게 넘길까요?</p>
                      <div className="flex flex-wrap gap-2">
                        {free.map((c) => (
                          <Button key={c.id} size="sm" disabled={busy} onClick={() => window.confirm(`${r.summary} 근무를 ${c.name}님에게 넘길까요?`) && approve.mutate({ id: r.id, staffId: c.id })}>
                            {c.name}
                          </Button>
                        ))}
                      </div>
                    </>
                  ) : (
                    <p className="text-xs text-muted">넘겨받을 수 있는 사람이 없습니다. 근무표에서 직접 고치거나 거절해 주세요.</p>
                  )}
                  {blocked.length > 0 && (
                    <ul className="text-xs text-muted">
                      {blocked.map((c) => (
                        <li key={c.id}>
                          {c.name}: {c.blocked}
                        </li>
                      ))}
                    </ul>
                  )}
                </div>
              )}
            </li>
          );
        })}
      </ul>
    </Card>
  );
}
