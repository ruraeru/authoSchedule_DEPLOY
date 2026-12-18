import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useRef, useState } from 'react';
import { api } from '../api';
import { keys, useAllStaff, useStore } from '../api/queries';
import Icon from '../components/Icon';
import PageHeader from '../components/PageHeader';
import { Avatar, Badge, Button, Card, cx, Field, inputBase, inputClass, QueryState, Segmented } from '../components/ui';
import { DEDUCTION_LABELS } from '../lib/payroll';
import { sortParts } from '../lib/rules';
import ShareLink from '../components/ShareLink';
import { addMonths, DAY_LABELS, md, monthOf, ymd } from '../lib/time';
import type { DeductionType, EmploymentType, Part, Staff, WorkTime } from '../types';

type Filter = 'ALL' | EmploymentType | 'RETIRED';

const PART_TONE: Record<string, string> = { open: 'bg-open-bg text-open', middle: 'bg-middle-bg text-middle', close: 'bg-close-bg text-close', staff: 'bg-staff-bg text-staff' };

const DEFAULT_TIME: WorkTime = { start: '09:00', end: '18:00' };
// 기본은 월~금 09–18
const defaultHours = () => DAY_LABELS.map((_, i) => (i < 5 ? { ...DEFAULT_TIME } : null));

const THIS_MONTH = () => monthOf(ymd(new Date())).slice(0, 7);
/** "1월", 올해가 아니면 "27년 1월" */
const monthName = (m: string) => `${m.slice(0, 4) === THIS_MONTH().slice(0, 4) ? '' : `${m.slice(2, 4)}년 `}${Number(m.slice(5))}월`;
/** 이번 달부터의 달별 가능 시간: "1·2월 따로". 없으면 빈 문자열 */
const monthHint = (s: Staff) => {
  const months = Object.keys(s.monthParts ?? {}).filter((m) => m >= THIS_MONTH()).sort();
  return months.length ? `${months.map((m) => Number(m.slice(5))).join('·')}월 따로` : '';
};

const blank = (type: EmploymentType): Staff => ({
  id: 0,
  name: '',
  employmentType: type,
  title: type === 'FULL_TIME' ? '정직원' : '알바',
  hourlyWage: 10320,
  isMinor: false,
  availableParts: Array.from({ length: 7 }, () => []),
  workHours: type === 'FULL_TIME' ? defaultHours() : null,
  phone: '',
  daysOff: [],
  deductionType: 'NONE',
});

export default function StaffPage() {
  const staffQ = useAllStaff();
  const storeQ = useStore();
  const store = storeQ.data;
  const [filter, setFilter] = useState<Filter>('ALL');
  const [editing, setEditing] = useState<Staff | null>(null);

  if (!staffQ.data || !store) return <QueryState queries={[staffQ, storeQ]} />;
  const retired = staffQ.data.filter((s) => s.retiredAt);
  const staff = staffQ.data.filter((s) => !s.retiredAt);
  const list = filter === 'RETIRED' ? retired : staff.filter((s) => filter === 'ALL' || s.employmentType === filter);
  const count = (t: EmploymentType) => staff.filter((s) => s.employmentType === t).length;

  return (
    <div>
      <PageHeader
        title="직원·알바생 관리"
        sub="직원은 요일별 고정 근무 시각으로, 알바생은 가능한 파트 안에서 필요한 인원만 배치합니다."
        actions={
          <Button variant="primary" onClick={() => setEditing(blank(filter === 'FULL_TIME' ? 'FULL_TIME' : 'PART_TIME'))}>
            <Icon name="plus" />
            구성원 추가
          </Button>
        }
      />
      <ShareLink code={store.shareCode} storeName={store.name} className="mb-4" />
      <div className="mb-4">
        <Segmented<Filter>
          value={filter}
          onChange={setFilter}
          options={[
            { value: 'ALL', label: `전체 ${staff.length}` },
            { value: 'FULL_TIME', label: `직원 ${count('FULL_TIME')}` },
            { value: 'PART_TIME', label: `알바생 ${count('PART_TIME')}` },
            ...(retired.length ? [{ value: 'RETIRED' as const, label: `퇴사 ${retired.length}` }] : []),
          ]}
        />
      </div>

      <div className={cx('grid grid-cols-1 items-start gap-4', editing && 'xl:grid-cols-[1fr_420px]')}>
        <Card className="overflow-x-auto">
          <table className="w-full text-sm sm:min-w-[720px]">
            <thead className="border-b border-line text-left text-xs text-muted">
              <tr>
                <th className="px-4 py-3 font-normal">이름</th>
                <th className="px-4 py-3 font-normal">고용 형태</th>
                <th className="hidden px-4 py-3 text-right font-normal sm:table-cell">시급</th>
                <th className="whitespace-nowrap px-4 py-3 font-normal">가능 시간</th>
                <th className="hidden px-4 py-3 font-normal sm:table-cell">연락처</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {list.map((s) => (
                <tr key={s.id} onClick={() => setEditing(structuredClone(s))} className={cx('cursor-pointer hover:bg-bg', editing?.id === s.id && 'bg-brand-subtle')}>
                  <td className="px-4 py-3">
                    <div className="flex items-center gap-2.5">
                      <Avatar name={s.name} id={s.id} />
                      {/* 좁은 화면에서 이름이 글자마다 꺾이지 않게: 이름은 한 줄, 배지만 다음 줄로 */}
                      <div className="flex min-w-0 flex-wrap items-center gap-x-2.5 gap-y-1">
                        <span className="whitespace-nowrap font-medium">{s.name}</span>
                        {s.isMinor && <Badge>연소자</Badge>}
                        {s.retiredAt && <Badge>퇴사 {md(s.retiredAt)}</Badge>}
                      </div>
                    </div>
                  </td>
                  <td className="px-4 py-3">
                    {s.employmentType === 'FULL_TIME' ? <Badge tone="staff">직원 · {s.title}</Badge> : <span className="whitespace-nowrap text-muted">알바 · 파트 근무</span>}
                  </td>
                  <td className="hidden px-4 py-3 text-right tabular-nums sm:table-cell">{s.hourlyWage.toLocaleString()}원</td>
                  <td className="px-4 py-3">
                    {/* 직원은 고정 근무 시각으로 짜므로 제출을 기다리지 않는다(대시보드 배지와 같은 기준) */}
                    {s.availabilitySubmittedAt ? (
                      <span className="whitespace-nowrap tabular-nums">제출 {md(s.availabilitySubmittedAt.slice(0, 10))}</span>
                    ) : (
                      <span className="whitespace-nowrap text-muted">{s.employmentType === 'FULL_TIME' ? '–' : '미제출'}</span>
                    )}
                    {s.employmentType === 'PART_TIME' && monthHint(s) && <span className="whitespace-nowrap text-muted"> · {monthHint(s)}</span>}
                  </td>
                  <td className="hidden px-4 py-3 text-muted sm:table-cell">{s.phone}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
        {editing && <StaffForm key={editing.id || 'new'} initial={editing} parts={sortParts(store.parts)} minWage={store.minimumWage} onClose={() => setEditing(null)} />}
      </div>
    </div>
  );
}

function StaffForm({ initial, parts, minWage, onClose }: { initial: Staff; parts: Part[]; minWage: number; onClose: () => void }) {
  const qc = useQueryClient();
  const [s, setS] = useState(initial);
  const [newOff, setNewOff] = useState('');
  const set = (p: Partial<Staff>) => setS((x) => ({ ...x, ...p }));
  const done = () => {
    qc.invalidateQueries({ queryKey: keys.staff });
    qc.invalidateQueries({ queryKey: keys.schedules });
    // 구성원 수가 바뀌면 자동 판정 규모도 바뀐다
    qc.invalidateQueries({ queryKey: keys.store });
    onClose();
  };
  // 연달아 두 번 눌러도 한 번만 보낸다: 버튼의 disabled는 다시 그려진 뒤에야 걸린다
  const sending = useRef(false);
  const save = useMutation({
    onError: () => (sending.current = false),
    // 달 표를 안 고쳤으면 보내지 않는다: 폼을 연 사이 알바생이 낸 달 표를 옛 값으로 덮지 않게
    mutationFn: () => api.saveStaff(s.monthParts === initial.monthParts ? { ...s, monthParts: undefined } : s),
    onSuccess: done,
  });
  const remove = useMutation({ mutationFn: () => api.deleteStaff(s.id), onSuccess: done });
  const retire = useMutation({ mutationFn: () => (initial.retiredAt ? api.restoreStaff(s.id) : api.retireStaff(s.id)), onSuccess: done });
  const resetPin = useMutation({ mutationFn: () => api.resetPin(s.id), onSuccess: () => qc.invalidateQueries({ queryKey: keys.staff }) });
  const full = s.employmentType === 'FULL_TIME';
  const daysOff = s.daysOff ?? [];
  // 오름차순, 중복 없음
  const addOff = () => {
    if (!newOff) return;
    set({ daysOff: [...new Set([...daysOff, newOff])].sort() });
    setNewOff('');
  };
  const wh = s.workHours ?? defaultHours();
  const noDay = wh.every((w) => !w);
  const badHours = full && (noDay || wh.some((w) => w && w.start >= w.end));
  const setDay = (d: number, w: WorkTime | null) => set({ workHours: wh.map((x, i) => (i === d ? w : x)) });
  // 새로 켠 요일은 바로 앞 근무 요일 시각을 따른다
  const prevTime = (d: number) => wh.slice(0, d).reverse().find(Boolean) ?? wh.find(Boolean) ?? DEFAULT_TIME;

  const setType = (t: EmploymentType) =>
    set({
      employmentType: t,
      title: t === 'FULL_TIME' ? '정직원' : s.isMinor ? '연소자' : '알바',
      workHours: t === 'FULL_TIME' ? (s.workHours ?? defaultHours()) : null,
      isMinor: t === 'FULL_TIME' ? false : s.isMinor,
    });
  // 순서는 시작 시각 순
  const ids = parts.map((p) => p.id);
  // 고치는 표: ''는 기본 표, 'YYYY-MM'은 그 달만의 표. 그 달 표가 없으면 기본 표를 보여 주고, 칸을 바꾸는 순간 그 달 표가 생긴다
  const [target, setTarget] = useState('');
  const monthParts = s.monthParts ?? {};
  const months = [...new Set([...Object.keys(monthParts), ...[0, 1, 2].map((i) => addMonths(`${THIS_MONTH()}-01`, i).slice(0, 7))])].sort();
  const table = (target && monthParts[target]) || s.availableParts;
  const setTable = (next: string[][]) => set(target ? { monthParts: { ...monthParts, [target]: next } } : { availableParts: next });
  const dropMonth = () => set({ monthParts: Object.fromEntries(Object.entries(monthParts).filter(([m]) => m !== target)) });
  const toggle = (d: number, id: string) => setTable(table.map((row, i) => (i !== d ? row : ids.filter((x) => (x === id ? !row.includes(x) : row.includes(x))))));
  const toggleDay = (d: number) => setTable(table.map((row, i) => (i !== d ? row : row.length ? [] : ids)));
  // 모든 요일에 켜져 있으면 다 끄고, 아니면 다 켠다
  const togglePart = (id: string) => {
    const on = !table.every((row) => row.includes(id));
    setTable(table.map((row) => ids.filter((x) => (x === id ? on : row.includes(x)))));
  };

  return (
    <Card className="space-y-4 p-5">
      <div className="flex items-center justify-between">
        <h2 className="font-bold">{s.id ? `${initial.name} 정보` : '구성원 추가'}</h2>
        <button onClick={onClose} className="text-muted hover:text-ink" aria-label="닫기">
          <Icon name="x" size={18} />
        </button>
      </div>
      <Segmented<EmploymentType>
        value={s.employmentType}
        onChange={setType}
        options={[
          { value: 'PART_TIME', label: '알바생 (파트 근무)' },
          { value: 'FULL_TIME', label: '직원' },
        ]}
      />
      <div className="grid grid-cols-2 gap-3">
        <Field label="이름">
          <input className={inputClass} value={s.name} onChange={(e) => set({ name: e.target.value })} />
        </Field>
        <Field label={full ? '직함' : '연락처'}>
          {full ? (
            <input className={inputClass} value={s.title} onChange={(e) => set({ title: e.target.value })} placeholder="매니저, 정직원…" />
          ) : (
            <input className={inputClass} value={s.phone} onChange={(e) => set({ phone: e.target.value })} />
          )}
        </Field>
        <Field label={full ? '통상시급' : '시급'} hint={s.hourlyWage < minWage ? `최저임금 ${minWage.toLocaleString()}원 미만` : undefined}>
          <input type="number" className={inputClass} value={s.hourlyWage} step={10} onChange={(e) => set({ hourlyWage: Number(e.target.value) })} />
        </Field>
        {full && (
          <Field label="연락처">
            <input className={inputClass} value={s.phone} onChange={(e) => set({ phone: e.target.value })} />
          </Field>
        )}
      </div>
      {!full && (
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" className="size-4 accent-brand" checked={s.isMinor} onChange={(e) => set({ isMinor: e.target.checked, title: e.target.checked ? '연소자' : '알바' })} />
          연소근로자 (만 18세 미만 · 1일 7시간, 22시 이후 근무 불가)
        </label>
      )}
      <div>
        <span className="mb-1.5 block text-caption font-medium">공제</span>
        {/* 값이 없으면(옛 데이터) 없음으로 보이고, 고르지 않으면 저장에 빠져 서버 값이 그대로다 */}
        <Segmented<DeductionType>
          value={s.deductionType ?? 'NONE'}
          onChange={(deductionType) => set({ deductionType })}
          options={(Object.keys(DEDUCTION_LABELS) as DeductionType[]).map((value) => ({ value, label: DEDUCTION_LABELS[value] }))}
        />
        <p className="mt-1 text-micro text-muted">급여 내보내기·알바생 급여 명세서의 공제를 이 방식으로 계산합니다. 4대보험은 근로자 부담분만, 근로소득세는 빠집니다.</p>
      </div>

      <div>
        <div className="mb-1.5 flex flex-wrap items-baseline justify-between gap-x-3">
          <span className="text-caption font-medium">{full ? '고정 근무 요일·시간' : '가능한 근무 파트'}</span>
          <span className="text-micro text-muted">{full ? '요일을 눌러 근무·쉼 전환' : '자동 생성은 여기서 고른 파트 안에서 필요한 인원만 배치합니다. 요일·파트 이름을 누르면 한 줄 전체 전환'}</span>
        </div>
        {full ? (
          <div className="space-y-1.5">
            {DAY_LABELS.map((d, di) => {
              const w = wh[di];
              return (
                <div key={d} className="flex items-center gap-2 text-sm">
                  <button
                    onClick={() => setDay(di, w ? null : { ...prevTime(di) })}
                    aria-pressed={!!w}
                    aria-label={`${d}요일 근무`}
                    className={cx('h-8 w-9 shrink-0 rounded-md text-xs', w ? 'bg-staff-bg font-medium text-staff' : 'bg-brand-subtle text-muted hover:bg-line')}
                  >
                    {d}
                  </button>
                  {w ? (
                    <>
                      <input type="time" step={900} aria-label={`${d} 출근`} className={cx(inputBase, 'h-8 w-28')} value={w.start} onChange={(e) => setDay(di, { ...w, start: e.target.value })} />
                      –
                      <input type="time" step={900} aria-label={`${d} 퇴근`} className={cx(inputBase, 'h-8 w-28')} value={w.end} onChange={(e) => setDay(di, { ...w, end: e.target.value })} />
                      {w.start >= w.end && <span className="text-xs text-danger">시각 확인</span>}
                    </>
                  ) : (
                    <span className="text-xs text-muted">쉼</span>
                  )}
                </div>
              );
            })}
            {noDay && <p className="text-xs text-danger">근무 요일을 하나 이상 고르세요.</p>}
          </div>
        ) : !parts.length ? (
          <p className="text-xs text-muted">매장 설정에서 알바생 근무 파트를 먼저 추가하세요.</p>
        ) : (
          <div>
            <div className="mb-2">
              <Segmented
                value={target}
                onChange={setTarget}
                options={[{ value: '', label: '기본' }, ...months.map((m) => ({ value: m, label: monthParts[m] ? `${monthName(m)} · 따로` : monthName(m) }))]}
              />
            </div>
            {target && (
              <p className="mb-2 flex flex-wrap items-center justify-between gap-2 text-micro text-muted">
                {monthParts[target] ? `${monthName(target)}에는 이 표만 씁니다.` : `${monthName(target)}만의 표가 없어 기본 표를 따릅니다. 칸을 바꾸면 ${monthName(target)}만의 표가 생깁니다.`}
                {monthParts[target] && (
                  <Button size="sm" onClick={dropMonth}>
                    기본으로 되돌리기
                  </Button>
                )}
              </p>
            )}
            {/* 폼 너비(420px) 안에 7일이 다 보이도록 요일 칸은 남은 너비를 나눠 쓴다 */}
            <div className="grid items-center gap-1" style={{ gridTemplateColumns: 'minmax(72px, max-content) repeat(7, minmax(0, 1fr))' }}>
              <span />
              {DAY_LABELS.map((d, di) => (
                <button key={d} onClick={() => toggleDay(di)} className="text-center text-xs text-muted hover:text-ink">
                  {d}
                </button>
              ))}
              {parts.map((p) => (
                <div key={p.id} className="contents">
                  <button onClick={() => togglePart(p.id)} className="pr-2 text-left text-xs leading-tight hover:underline">
                    <span className="font-medium">{p.name}</span>
                    <br />
                    <span className="text-micro text-muted">
                      {p.start}–{p.end}
                    </span>
                  </button>
                  {DAY_LABELS.map((d, di) => {
                    const on = table[di]?.includes(p.id);
                    return (
                      <button
                        key={d}
                        onClick={() => toggle(di, p.id)}
                        aria-label={`${d} ${p.name}`}
                        aria-pressed={on}
                        className={cx('grid h-[30px] place-items-center rounded-md text-xs', on ? PART_TONE[p.tone] : 'bg-brand-subtle text-muted hover:bg-line')}
                      >
                        {on && <Icon name="check" size={14} />}
                      </button>
                    );
                  })}
                </div>
              ))}
            </div>
          </div>
        )}
      </div>

      <div>
        <div className="mb-1.5 flex items-baseline justify-between">
          <span className="text-caption font-medium">휴무 요청</span>
          <span className="text-micro text-muted">이 날짜에는 근무를 배치하지 않습니다</span>
        </div>
        <div className="flex items-center gap-2">
          <input type="date" aria-label="휴무 날짜" className={cx(inputBase, 'h-8 flex-1')} value={newOff} onChange={(e) => setNewOff(e.target.value)} />
          <Button size="sm" onClick={addOff} disabled={!newOff}>
            추가
          </Button>
        </div>
        {daysOff.length > 0 && (
          <ul className="mt-2 flex flex-wrap gap-1.5">
            {daysOff.map((d) => (
              <li key={d} className="flex items-center gap-1 rounded-control bg-brand-subtle py-1 pl-2.5 pr-1.5 text-caption tabular-nums">
                {d}
                <button onClick={() => set({ daysOff: daysOff.filter((x) => x !== d) })} className="text-muted hover:text-ink" aria-label={`${d} 휴무 삭제`}>
                  <Icon name="x" size={14} />
                </button>
              </li>
            ))}
          </ul>
        )}
      </div>

      {initial.hasPin && (
        <div className="flex items-center justify-between gap-3 text-caption">
          <span className="text-muted">{resetPin.isSuccess ? 'PIN을 지웠습니다. 링크에서 새로 정하면 됩니다.' : '알바생 링크 PIN이 정해져 있습니다.'}</span>
          {!resetPin.isSuccess && (
            <Button size="sm" disabled={resetPin.isPending} onClick={() => window.confirm(`${initial.name}님의 PIN을 지울까요? 링크에서 새 PIN을 정해야 다시 들어올 수 있습니다.`) && resetPin.mutate()}>
              PIN 초기화
            </Button>
          )}
        </div>
      )}
      {(save.error || remove.error || resetPin.error || retire.error) && <p className="text-sm text-danger">{(save.error ?? remove.error ?? resetPin.error ?? retire.error)!.message}</p>}
      {s.id > 0 && <p className="text-micro text-muted">퇴사 처리는 지난 근무와 인건비 기록을 남깁니다. 삭제는 그 사람의 근무 기록까지 모두 지웁니다.</p>}
      <div className="flex flex-wrap gap-2 pt-1">
        {s.id > 0 && (
          <Button variant="danger" onClick={() => window.confirm(`${initial.name}님을 삭제할까요? 지난 근무표의 배치와 인건비 기록도 함께 삭제됩니다. 기록을 남기려면 퇴사 처리를 쓰세요.`) && remove.mutate()}>
            삭제
          </Button>
        )}
        {s.id > 0 && (
          <Button
            disabled={retire.isPending}
            onClick={() =>
              (initial.retiredAt || window.confirm(`${initial.name}님을 퇴사 처리할까요? 오늘 뒤의 근무는 모든 근무표에서 빠지고, 새 근무표와 알바생 링크에 나오지 않습니다. 지난 기록은 남습니다.`)) && retire.mutate()
            }
          >
            {initial.retiredAt ? '퇴사 취소' : '퇴사 처리'}
          </Button>
        )}
        <Button variant="primary" className="ml-auto" disabled={!s.name.trim() || badHours || save.isPending}
          onClick={() => {
            if (sending.current) return;
            sending.current = true;
            save.mutate();
          }}
        >
          저장
        </Button>
      </div>
    </Card>
  );
}
