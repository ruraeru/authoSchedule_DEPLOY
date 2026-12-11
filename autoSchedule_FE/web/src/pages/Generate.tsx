import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState, type ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';
import { api } from '../api';
import { keys, useSchedules, useStaff, useStore } from '../api/queries';
import Icon from '../components/Icon';
import PageHeader from '../components/PageHeader';
import { Button, Card, cx, QueryState } from '../components/ui';
import { addMonths, md, monthEnd, monthLabel, monthOf, ymd } from '../lib/time';
import type { GenerateRequest } from '../types';

export function Choice({ active, onClick, title, desc }: { active: boolean; onClick: () => void; title: string; desc: string }) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-pressed={active}
      className={cx('rounded-control border bg-surface px-4 py-3.5 text-left', active ? 'border-ink ring-[0.5px] ring-ink' : 'border-line-strong hover:bg-bg')}
    >
      <div className="flex items-center justify-between gap-2 text-sm font-medium">
        {title}
        {active && <Icon name="check" />}
      </div>
      <div className="mt-1 text-xs text-muted">{desc}</div>
    </button>
  );
}

export function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div>
      <h2 className="mb-2.5 text-sm font-bold">{title}</h2>
      {children}
    </div>
  );
}

export default function Generate() {
  const staffQ = useStaff();
  const storeQ = useStore();
  const schedulesQ = useSchedules();
  const [staff, store, schedules] = [staffQ.data, storeQ.data, schedulesQ.data];
  const navigate = useNavigate();
  const qc = useQueryClient();
  const thisMonth = monthOf(ymd(new Date()));
  const months = [0, 1, 2, 3].map((i) => addMonths(thisMonth, i));
  const [req, setReq] = useState<GenerateRequest>({
    periodStart: months[1],
    weeklyHolidayPay: 'MINIMIZE',
    priority: 'FAIRNESS',
    engine: 'RULE',
  });
  const gen = useMutation({
    mutationFn: api.generateSchedule,
    onSuccess: (r) => {
      // AI는 서버가 뒤에서 만든다: 목록으로 가서 진행 상황을 본다
      if ('state' in r) {
        qc.setQueryData(keys.generation, r);
        return navigate('/schedules');
      }
      qc.invalidateQueries({ queryKey: keys.schedules });
      navigate(`/schedules/${r.id}`);
    },
  });

  if (!staff || !store || !schedules) return <QueryState queries={[staffQ, storeQ, schedulesQ]} />;
  // 같은 달의 작성 중 근무표는 새 근무표로 바뀐다 (확정된 건 남는다)
  const draft = schedules.find((s) => s.periodStart === req.periodStart && s.status !== 'CONFIRMED');
  const submit = () => (!draft || window.confirm(`${monthLabel(req.periodStart)} 작성 중 근무표(근무 ${draft.shifts.length}건)를 지우고 새로 만들까요?`)) && gen.mutate(req);
  const set = (p: Partial<GenerateRequest>) => setReq((r) => ({ ...r, ...p }));
  // 고른 달만의 가능 시간을 낸 알바생 수. 서버가 그 표로 배치한다
  const ownTable = staff.filter((s) => s.employmentType === 'PART_TIME' && s.monthParts?.[req.periodStart.slice(0, 7)]).length;

  return (
    <div className="max-w-3xl">
      <PageHeader title="자동 생성" sub="조건을 고르면 직원 고정 근무를 깔고, 알바생은 가능한 파트 안에서 필요한 인원만 배치합니다. 바로 만들어져요." />
      <Card className="space-y-7 p-6">
        <Section title="기간">
          <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
            {months.map((m) => (
              <Choice key={m} active={req.periodStart === m} onClick={() => set({ periodStart: m })} title={monthLabel(m)} desc={`${md(m)} – ${md(monthEnd(m))}`} />
            ))}
          </div>
          {ownTable > 0 && (
            <p className="mt-2 text-caption text-muted">
              알바생 {ownTable}명은 {Number(req.periodStart.slice(5, 7))}월만의 가능 시간으로 배치합니다.
            </p>
          )}
        </Section>
        <Section title="주휴수당">
          <div className="grid gap-2 sm:grid-cols-2">
            <Choice active={req.weeklyHolidayPay === 'MINIMIZE'} onClick={() => set({ weeklyHolidayPay: 'MINIMIZE' })} title="최소화" desc="알바생을 가능하면 주 15시간 미만으로 배치" />
            <Choice active={req.weeklyHolidayPay === 'ALLOW'} onClick={() => set({ weeklyHolidayPay: 'ALLOW' })} title="허용" desc="주휴수당은 피하지 않고 계산만" />
          </div>
        </Section>
        <Section title="우선순위">
          <div className="grid gap-2 sm:grid-cols-2">
            <Choice active={req.priority === 'FAIRNESS'} onClick={() => set({ priority: 'FAIRNESS' })} title="공평 배분" desc="알바생 간 근무시간 차이를 줄임" />
            <Choice active={req.priority === 'COST'} onClick={() => set({ priority: 'COST' })} title="인건비 절감" desc="필요 인원만큼만 최소 배치" />
          </div>
        </Section>
        <label className="flex cursor-pointer items-start gap-3 text-sm">
          <input type="checkbox" className="mt-0.5 size-4 accent-brand" checked={req.engine === 'AI'} onChange={(e) => set({ engine: e.target.checked ? 'AI' : 'RULE' })} />
          <span>
            <span className="block font-medium">AI로 생성 (선택)</span>
            <span className="block text-xs text-muted">몇 분 걸리고 실패할 수 있어요. 만드는 동안 다른 화면을 써도 되고, 근무표 목록에서 진행 상황을 볼 수 있어요. 구성원 이름은 빼고 번호로만 전달합니다.</span>
          </span>
        </label>
        {gen.error && <p role="alert" className="text-sm text-danger">생성 실패: {gen.error.message}</p>}
        <div className="flex items-center justify-end gap-3">
          {!staff.length && <span className="text-sm text-muted">직원·알바생을 먼저 등록하세요.</span>}
          <Button variant="primary" onClick={submit} disabled={!staff.length || gen.isPending}>
            {gen.isPending ? '만드는 중…' : req.engine === 'AI' ? 'AI로 생성' : '자동 생성'}
          </Button>
        </div>
      </Card>
    </div>
  );
}
