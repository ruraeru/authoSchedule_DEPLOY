import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { keys, useGeneration, useSchedules } from '../api/queries';
import Icon from '../components/Icon';
import PageHeader from '../components/PageHeader';
import { Badge, Button, buttonClass, Card, QueryState } from '../components/ui';
import { md, monthLabel, won } from '../lib/time';
import type { Schedule } from '../types';

const SOURCE = { AI: 'AI 생성', TEMPLATE: '템플릿', MANUAL: '직접 작성' };
// source는 규칙 생성도 AI로 남는다. engine이 RULE이면 자동 생성
const sourceLabel = (s: Schedule) => (s.source === 'AI' && s.engine === 'RULE' ? '자동 생성' : SOURCE[s.source]);

/** AI 생성은 서버가 뒤에서 만든다. 만드는 중·완성·실패를 목록 위에 알린다 */
function GenerationNotice() {
  const g = useGeneration().data;
  const qc = useQueryClient();
  const dismiss = useMutation({ mutationFn: api.dismissGeneration, onSuccess: () => qc.invalidateQueries({ queryKey: keys.generation }) });
  const done = g?.state === 'DONE';
  // 완성되면 새 근무표가 목록에 보이게 한다
  useEffect(() => {
    if (done) qc.invalidateQueries({ queryKey: keys.schedules });
  }, [done, qc]);
  if (!g || g.state === 'NONE' || !g.periodStart) return null;
  const month = monthLabel(g.periodStart);
  const close = (
    <Button size="sm" variant="ghost" onClick={() => dismiss.mutate()} disabled={dismiss.isPending}>
      닫기
    </Button>
  );
  if (g.state === 'RUNNING')
    return (
      <Card className="mb-3">
      <div role="status" className="flex items-center gap-3 px-6 py-4">
        <span className="size-2 shrink-0 animate-pulse rounded-full bg-ink" />
        <div className="flex-1">
          <div className="text-sm font-medium">AI가 {month} 근무표를 만들고 있어요</div>
          <div className="text-xs text-muted">
            <span className="tabular-nums">
              {Math.floor(g.elapsedSeconds / 60)}:{String(g.elapsedSeconds % 60).padStart(2, '0')}
            </span>{' '}
            경과 · 보통 1~3분 걸려요. 다른 화면을 써도 계속 만들어집니다.
          </div>
        </div>
      </div>
      </Card>
    );
  if (g.state === 'FAILED')
    return (
      <Card className="mb-3">
      <div role="alert" className="flex items-center gap-3 px-6 py-4">
        <div className="flex-1">
          <div className="text-sm font-medium text-danger">{month} 근무표 AI 생성에 실패했어요</div>
          <div className="text-xs text-muted">{g.error}</div>
        </div>
        <Link to="/schedules/new" className={buttonClass('secondary', 'sm')}>다시 만들기</Link>
        {close}
      </div>
      </Card>
    );
  return (
    <Card className="mb-3">
      <div role="status" className="flex items-center gap-3 px-6 py-4">
      <Icon name="check" className="text-success" />
      <div className="flex-1 text-sm font-medium">AI가 {month} 근무표를 완성했어요</div>
      <Link to={`/schedules/${g.scheduleId}`} className={buttonClass('secondary', 'sm')}>열기</Link>
      {close}
    </div>
      </Card>
  );
}

export default function Schedules() {
  const q = useSchedules();
  const data = q.data;
  const qc = useQueryClient();
  const remove = useMutation({
    mutationFn: api.deleteSchedule,
    onSuccess: (_, id) => {
      qc.removeQueries({ queryKey: keys.schedule(id) });
      qc.invalidateQueries({ queryKey: keys.schedules });
    },
  });
  if (!data) return <QueryState queries={[q]} />;
  return (
    <div>
      <PageHeader
        title="근무표"
        sub="월 단위 근무표 목록"
        actions={
          <>
            <Link to="/schedules/manual" className={buttonClass()}>직접 만들기</Link>
            <Link to="/schedules/new" className={buttonClass('primary')}>자동 생성</Link>
          </>
        }
      />
      {remove.error && <p className="mb-3 text-sm text-danger">{remove.error.message}</p>}
      <GenerationNotice />
      <Card>
        {data.length === 0 && (
          <div className="p-8 text-center">
            <p className="text-sm text-muted">아직 근무표가 없습니다. 한 달 근무표를 만들어 두면 여기서 고치고 확정해 알바생에게 공유합니다.</p>
            <div className="mt-4 flex justify-center gap-2">
              <Link to="/schedules/new" className={buttonClass()}>자동 생성</Link>
              <Link to="/schedules/manual" className={buttonClass()}>직접 만들기</Link>
            </div>
          </div>
        )}
        <ul className="divide-y divide-line">
          {data.map((s) => (
            <li key={s.id} className="flex items-center hover:bg-bg">
              <Link to={`/schedules/${s.id}`} className="flex flex-1 items-center gap-3 py-4 pl-6">
                <div className="flex-1">
                  <div className="text-sm font-medium">{monthLabel(s.periodStart)}</div>
                  <div className="text-xs text-muted">
                    {md(s.periodStart)} – {md(s.periodEnd)} · 근무 {s.shifts.length}건 · {sourceLabel(s)}{s.totals && ` · 인건비 ${won(s.totals.totalLaborCost)}`}
                  </div>
                </div>
                {s.status === 'CONFIRMED' ? (
                  <span className="flex items-center gap-1 text-xs font-medium text-success">
                    <Icon name="check" size={14} />
                    확정
                  </span>
                ) : (
                  <Badge>작성 중</Badge>
                )}
                <Icon name="chevron-right" className="text-muted" />
              </Link>
              <div className="px-4">
                <Button
                  size="sm"
                  variant="ghost"
                  disabled={remove.isPending}
                  aria-label={`${monthLabel(s.periodStart)} 근무표 삭제`}
                  onClick={() =>
                    window.confirm(`${monthLabel(s.periodStart)} 근무표를 삭제할까요?${s.status === 'CONFIRMED' ? ' 확정된 근무표입니다.' : ''} 되돌릴 수 없습니다.`) && remove.mutate(s.id)
                  }
                >
                  삭제
                </Button>
              </div>
            </li>
          ))}
        </ul>
      </Card>
    </div>
  );
}
