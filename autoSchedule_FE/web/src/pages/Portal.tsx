// 알바생 화면: 가입 없이 매장 링크 → 이름 → PIN. 휴대폰 한 손 사용을 기준으로 한 세로 한 줄 구성
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useRef, useState, type MutableRefObject, type ReactNode } from 'react';
import { useParams } from 'react-router-dom';
import { ApiError } from '../api/errors';
import { EXPIRED, portal, session, type PortalChange, type PortalCover, type PortalMe, type PortalName, type PortalPayslip, type PortalSchedules, type PortalSession } from '../api/portal';
import Icon from '../components/Icon';
import { Badge, Button, Card, cx, inputBase, inputClass, QueryState } from '../components/ui';
import { DEDUCTION_LABELS } from '../lib/payroll';
import { sortShifts } from '../lib/rules';
import { rangeText } from '../lib/shiftTime';
import { addMonths, datesBetween, DAY_LABELS, dayLabel, monthEnd, monthLabel, monthOf, won, ymd } from '../lib/time';

type Tab = 'mine' | 'all' | 'avail' | 'pay';
const DISCARD = '제출하지 않은 변경이 있습니다. 버리고 넘어갈까요?';

/** ui.tsx 의 Segmented 와 같은 모양인데 휴대폰에서 누르기 좋게 44px 이다. tabs 면 탭 목록(좌우 화살표로 이동) */
function Chips<T extends string>({ value, options, onChange, tabs }: { value: T; options: { value: T; label: string }[]; onChange: (v: T) => void | boolean; tabs?: boolean }) {
  return (
    <div
      role={tabs ? 'tablist' : undefined}
      className="inline-flex max-w-full gap-0.5 overflow-x-auto rounded-full bg-brand-subtle p-1"
      onKeyDown={(e) => {
        const step = !tabs ? 0 : e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
        if (!step) return;
        e.preventDefault();
        const i = (options.findIndex((o) => o.value === value) + step + options.length) % options.length;
        // 거절되면(저장 안 한 변경) 포커스도 옮기지 않는다
        if (onChange(options[i].value) !== false) (e.currentTarget.children[i] as HTMLElement).focus();
      }}
    >
      {options.map((o) => {
        const on = o.value === value;
        return (
          <button
            key={o.value}
            type="button"
            {...(tabs ? { role: 'tab', 'aria-selected': on, tabIndex: on ? 0 : -1 } : { 'aria-pressed': on })}
            onClick={() => onChange(o.value)}
            className={cx('h-11 shrink-0 rounded-full px-3.5 text-caption whitespace-nowrap transition-colors', on ? 'border border-line bg-surface font-medium' : 'text-muted hover:text-ink')}
          >
            {o.label}
          </button>
        );
      })}
    </div>
  );
}

export default function Portal() {
  const { code = '' } = useParams();
  const [sess, setSess] = useState(() => session.get(code));
  const qc = useQueryClient();
  const entry = useQuery({ queryKey: ['portal', code], queryFn: () => portal.entry(code), retry: false });
  // 교체돼 없어진 링크: 예전에 받아 둔 매장 이름·명단이 남아 있어도 안내만 보여준다
  const invalid = entry.error instanceof ApiError && entry.error.status === 404;
  const leave = () => {
    session.clear(code);
    setSess(null);
  };
  // 링크가 아직 살아 있는지 다시 묻는다
  const recheck = useCallback(() => void qc.invalidateQueries({ queryKey: ['portal', code], exact: true }), [qc, code]);
  // 토큰이 거절되면(PIN 초기화·링크 교체) api/portal.ts 가 저장된 세션을 지우고 알린다
  useEffect(() => {
    const onExpired = () => {
      setSess(null);
      recheck();
    };
    window.addEventListener(EXPIRED, onExpired);
    return () => window.removeEventListener(EXPIRED, onExpired);
  }, [recheck]);
  useEffect(() => {
    if (!invalid) return;
    session.clear(code);
    setSess(null);
  }, [invalid, code]);
  // 나간 뒤에는 받아 둔 근무표·내 정보를 남기지 않는다
  useEffect(() => {
    if (!sess) qc.removeQueries({ predicate: (q) => q.queryKey[0] === 'portal' && q.queryKey[1] === code && q.queryKey.length > 2 });
  }, [sess, code, qc]);

  return (
    <div className="mx-auto min-h-dvh max-w-md px-4 pb-10">
      <header className="flex min-h-15 items-center justify-between gap-3 py-2">
        <h1 className="truncate text-lg font-bold">{(!invalid && entry.data?.storeName) || '근무표'}</h1>
        {sess && !invalid && (
          <button onClick={leave} className="inline-flex min-h-11 shrink-0 items-center text-caption text-muted underline underline-offset-2">
            {sess.name} · 나가기
          </button>
        )}
      </header>
      <main>
        {invalid || !entry.data ? (
          <QueryState queries={[entry]} />
        ) : sess ? (
          <Home code={code} sess={sess} onGone={recheck} />
        ) : (
          <Enter code={code} staff={entry.data.staff} onDone={setSess} />
        )}
      </main>
    </div>
  );
}

function Enter({ code, staff, onDone }: { code: string; staff: PortalName[]; onDone: (s: PortalSession) => void }) {
  const [who, setWho] = useState<PortalName | null>(null);
  const [pin, setPin] = useState('');
  const login = useMutation({
    mutationFn: () => portal.login(code, who!.id, pin),
    onSuccess: (s) => {
      session.set(code, s);
      onDone(s);
    },
    onError: () => setPin(''),
  });

  if (!staff.length) return <Card className="p-6 text-sm text-muted">등록된 구성원이 없습니다. 사장님께 문의해 주세요.</Card>;
  if (!who)
    return (
      <div>
        <p className="mb-3 text-sm text-muted">본인 이름을 눌러 주세요.</p>
        <ul className="space-y-2">
          {staff.map((s) => (
            <li key={s.id}>
              <button onClick={() => setWho(s)} className="flex h-14 w-full items-center justify-between rounded-control border border-line-strong bg-surface px-4 text-left font-medium hover:bg-bg">
                {s.name}
                <Icon name="chevron-right" className="text-muted" />
              </button>
            </li>
          ))}
        </ul>
      </div>
    );
  return (
    <form
      className="space-y-4"
      onSubmit={(e) => {
        e.preventDefault();
        login.mutate();
      }}
    >
      <p className="text-sm">
        <b>{who.name}</b>님, {who.hasPin ? 'PIN 4자리를 입력해 주세요.' : '처음 오셨네요. 앞으로 쓸 PIN 4자리를 정해 주세요.'}
      </p>
      <input
        autoFocus
        type="password"
        inputMode="numeric"
        autoComplete="off"
        pattern="\d{4}"
        maxLength={4}
        aria-label="PIN 4자리"
        className={cx(inputClass, 'h-14 text-center text-2xl tracking-[0.5em]')}
        value={pin}
        onChange={(e) => setPin(e.target.value.replace(/\D/g, ''))}
      />
      {login.error && (
        <p role="alert" className="text-sm text-danger">
          {login.error.message}
        </p>
      )}
      <Button type="submit" variant="primary" className="w-full" disabled={pin.length !== 4 || login.isPending}>
        {who.hasPin ? '들어가기' : 'PIN 정하고 들어가기'}
      </Button>
      <button type="button" onClick={() => setWho(null)} className="block min-h-11 w-full text-center text-caption text-muted underline underline-offset-2">
        다른 이름 고르기
      </button>
      {who.hasPin && <p className="text-center text-micro text-muted">PIN을 잊었으면 사장님께 초기화를 부탁하세요.</p>}
    </form>
  );
}

const TABS: { value: Tab; label: string }[] = [
  { value: 'mine', label: '내 근무' },
  { value: 'all', label: '전체 근무표' },
  { value: 'avail', label: '가능 시간' },
  { value: 'pay', label: '급여 명세서' },
];

function Home({ code, sess, onGone }: { code: string; sess: PortalSession; onGone: () => void }) {
  const [tab, setTab] = useState<Tab>('mine');
  // 가능 시간 탭에 제출하지 않은 변경이 있는지(Availability 가 적는다)
  const dirty = useRef(false);
  const go = (t: Tab) => {
    if (t !== tab && dirty.current && !window.confirm(DISCARD)) return false;
    setTab(t);
  };
  const schedules = useQuery({ queryKey: ['portal', code, 'schedules'], queryFn: () => portal.schedules(code), retry: false });
  const me = useQuery({ queryKey: ['portal', code, 'me'], queryFn: () => portal.me(code), retry: false });
  // 링크가 교체되면 서버가 404 로 답한다: 링크를 다시 확인해 안내 화면으로 보낸다(끊긴 토큰 401 은 Portal 이 받는다)
  const gone = [schedules.error, me.error].some((e) => e instanceof ApiError && e.status === 404);
  useEffect(() => {
    if (gone) onGone();
  }, [gone, onGone]);

  return (
    <div className="space-y-4">
      <Chips tabs value={tab} onChange={go} options={TABS} />
      <div role="tabpanel" aria-label={TABS.find((t) => t.value === tab)!.label} className="space-y-4">
        {tab === 'mine' && !!schedules.data?.changes?.length && <Changes changes={schedules.data.changes} />}
        {tab === 'avail' ? (
          me.data ? <Availability code={code} me={me.data} dirtyRef={dirty} /> : <QueryState queries={[me]} />
        ) : tab === 'pay' ? (
          <Payslips code={code} />
        ) : !schedules.data ? (
          <QueryState queries={[schedules]} />
        ) : !schedules.data.months.length ? (
          <Card className="p-6 text-sm text-muted">확정된 근무표가 아직 없습니다. 사장님이 확정하면 여기에 나옵니다.</Card>
        ) : tab === 'mine' ? (
          <Mine code={code} data={schedules.data} staffId={sess.staffId} />
        ) : (
          <All data={schedules.data} staffId={sess.staffId} />
        )}
      </div>
      {/* 이미 홈 화면에서 연 경우(standalone)에는 숨긴다 */}
      <p className="text-center text-micro text-muted [@media(display-mode:standalone)]:hidden">브라우저 메뉴에서 '홈 화면에 추가'를 누르면 앱처럼 열 수 있습니다.</p>
    </div>
  );
}

const partName = (data: PortalSchedules, id: string | null) => data.parts.find((p) => p.id === id)?.name ?? '근무';

function Row({ left, right, strong }: { left: ReactNode; right: ReactNode; strong?: boolean }) {
  return (
    <li className={cx('flex items-baseline justify-between gap-3 px-4 py-3 text-sm', strong && 'font-medium')}>
      <span>{left}</span>
      <span className="tabular-nums text-muted">{right}</span>
    </li>
  );
}

const KIND_LABELS = { ADDED: '추가', REMOVED: '취소', CHANGED: '변경' };

/** 확정된 근무표를 사장님이 고쳤을 때: 내 근무 위에 먼저 보여준다 */
function Changes({ changes }: { changes: PortalChange[] }) {
  return (
    <section className="rounded-card bg-warning-subtle">
      <h2 className="px-4 pt-3 text-sm font-bold">근무가 바뀌었습니다</h2>
      <ul className="px-4 pb-3 pt-1 text-sm">
        {changes.map((c, i) => (
          <li key={i} className="flex gap-2 py-1">
            <b className="shrink-0">{KIND_LABELS[c.kind] ?? '변경'}</b>
            <span className="tabular-nums">{c.summary}</span>
          </li>
        ))}
      </ul>
      <p className="px-4 pb-3 text-micro text-muted">최근 2주 동안 바뀐 내용입니다. 아래 근무는 바뀐 뒤 기준입니다.</p>
    </section>
  );
}

const COVER_DONE: Record<string, { label: string; tone: 'success' | 'danger' | 'neutral' }> = {
  APPROVED: { label: '승인됨', tone: 'success' },
  DECLINED: { label: '거절됨', tone: 'danger' },
  CLOSED: { label: '근무 변경됨', tone: 'neutral' },
};
const linkButton = 'inline-flex min-h-11 min-w-11 items-center justify-center text-caption text-muted underline underline-offset-2 disabled:opacity-40';

function Mine({ code, data, staffId }: { code: string; data: PortalSchedules; staffId: number }) {
  const qc = useQueryClient();
  const today = ymd(new Date());
  const attendance = data.attendance ?? [];
  // 자정을 넘겨 끝난 어제 근무도 퇴근을 누를 수 있는 동안은 보여준다
  const mine = sortShifts(data.months.flatMap((m) => m.shifts).filter((s) => s.staffId === staffId && (s.date >= today || attendance.some((a) => a.shiftId === s.id))));
  const covers = data.coverRequests ?? [];
  const done = covers.filter((c) => c.status !== 'OPEN');
  // 사유를 적고 있는 근무
  const [asking, setAsking] = useState<string | null>(null);
  const [reason, setReason] = useState('');
  // 성공하든 실패하든 다시 불러온다(그 사이 사장님이 근무를 바꿨을 수 있다)
  const reload = () => qc.invalidateQueries({ queryKey: ['portal', code, 'schedules'] });
  const request = useMutation({ mutationFn: (shiftId: string) => portal.requestCover(code, shiftId, reason.trim()), onSuccess: () => setAsking(null), onSettled: reload });
  const cancel = useMutation({ mutationFn: (c: PortalCover) => portal.cancelCover(code, c.id), onSettled: reload });
  const clock = useMutation({ mutationFn: (v: { shiftId: string; out: boolean }) => (v.out ? portal.clockOut(code, v.shiftId) : portal.clockIn(code, v.shiftId)), onSettled: reload });
  const error = request.error ?? cancel.error ?? clock.error;
  const ask = (shiftId: string | null) => {
    request.reset();
    cancel.reset();
    clock.reset();
    setReason('');
    setAsking(shiftId);
  };

  return (
    <>
      {done.length > 0 && (
        <Card className="px-4 py-3">
          <h2 className="text-sm font-bold">대타 요청 결과</h2>
          <ul className="pt-1 text-sm">
            {done.map((c) => (
              <li key={c.id} className="flex items-center justify-between gap-2 py-1">
                <span className="tabular-nums">{c.summary}</span>
                <Badge tone={COVER_DONE[c.status]?.tone}>{COVER_DONE[c.status]?.label ?? c.status}</Badge>
              </li>
            ))}
          </ul>
        </Card>
      )}
      {error && (
        <p role="alert" className="text-sm text-danger">
          {error.message}
        </p>
      )}
      {!mine.length ? (
        <Card className="p-6 text-sm text-muted">오늘 이후로 잡힌 근무가 없습니다.</Card>
      ) : (
        <Card>
          <ul className="divide-y divide-line">
            {mine.map((s) => {
              const open = covers.find((c) => c.status === 'OPEN' && c.shiftId === s.id);
              const att = attendance.find((a) => a.shiftId === s.id);
              return (
                <li key={s.id} className="px-4 py-1 text-sm">
                  <div className="flex items-center justify-between gap-3">
                    <span className="py-2 font-medium">
                      {dayLabel(s.date)}
                      {s.date === today && ' (오늘)'}
                      <span className="ml-2 font-normal tabular-nums text-muted">
                        {partName(data, s.partId)} {rangeText(s.start, s.end)}
                      </span>
                    </span>
                    {open ? (
                      <span className="flex shrink-0 items-center gap-2">
                        <Badge tone="warning">대타 요청함</Badge>
                        <button type="button" className={linkButton} disabled={cancel.isPending} onClick={() => cancel.mutate(open)}>
                          취소
                        </button>
                      </span>
                    ) : (
                      // 퇴근 전이라 남아 있는 어제 근무와 이미 퇴근한 근무는 대타를 요청할 수 없다(서버도 400)
                      asking !== s.id &&
                      s.date >= today &&
                      !att?.clockOut && (
                        <button type="button" className={cx(linkButton, 'shrink-0')} onClick={() => ask(s.id)}>
                          대타 요청
                        </button>
                      )
                    )}
                  </div>
                  {att && (
                    <div className="flex items-center justify-between gap-3 pb-2">
                      <span className="tabular-nums text-muted">
                        {att.clockIn ? `출근 ${att.clockIn}` : '출근 전'}
                        {att.clockOut && ` · 퇴근 ${att.clockOut}`}
                      </span>
                      {!att.clockOut && (
                        <Button
                          size="sm"
                          className="min-h-11 min-w-16 shrink-0"
                          disabled={clock.isPending}
                          onClick={() => {
                            request.reset();
                            cancel.reset();
                            // 출근을 두 번 눌러 바로 퇴근이 찍히지 않게 퇴근만 한 번 더 묻는다
                            if (!att.clockIn || window.confirm('지금 퇴근으로 기록할까요? 되돌릴 수 없습니다.')) clock.mutate({ shiftId: s.id, out: !!att.clockIn });
                          }}
                        >
                          {att.clockIn ? '퇴근' : '출근'}
                        </Button>
                      )}
                    </div>
                  )}
                  {!open && asking === s.id && (
                    <form
                      className="space-y-2 pb-2"
                      onSubmit={(e) => {
                        e.preventDefault();
                        request.mutate(s.id);
                      }}
                    >
                      <input autoFocus maxLength={100} placeholder="사유 (안 써도 됩니다)" aria-label="대타 요청 사유" className={inputClass} value={reason} onChange={(e) => setReason(e.target.value)} />
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-micro text-muted">사장님이 다른 사람에게 넘기면 근무가 빠집니다.</span>
                        <span className="flex shrink-0 gap-2">
                          <Button type="button" size="sm" variant="ghost" className="min-h-11 min-w-12" onClick={() => ask(null)}>
                            닫기
                          </Button>
                          <Button type="submit" size="sm" variant="primary" className="min-h-11" disabled={request.isPending}>
                            요청 보내기
                          </Button>
                        </span>
                      </div>
                    </form>
                  )}
                </li>
              );
            })}
          </ul>
        </Card>
      )}
    </>
  );
}

function All({ data, staffId }: { data: PortalSchedules; staffId: number }) {
  const today = ymd(new Date());
  const [ym, setYm] = useState(() => (data.months.find((m) => m.yearMonth === today.slice(0, 7)) ?? data.months[0]).yearMonth);
  const month = data.months.find((m) => m.yearMonth === ym) ?? data.months[0];
  const all = datesBetween(`${month.yearMonth}-01`, monthEnd(`${month.yearMonth}-01`));
  // 이번 달은 오늘부터 보여준다
  const dates = all.some((d) => d >= today) ? all.filter((d) => d >= today) : all;
  const name = (id: number) => data.staff.find((s) => s.id === id)?.name ?? '?';
  return (
    <div className="space-y-3">
      {data.months.length > 1 && (
        <Chips value={month.yearMonth} onChange={setYm} options={data.months.map((m) => ({ value: m.yearMonth, label: monthLabel(`${m.yearMonth}-01`) }))} />
      )}
      {dates.map((d) => {
        const shifts = sortShifts(month.shifts.filter((s) => s.date === d));
        return (
          <Card key={d}>
            <div className="border-b border-line px-4 py-2 text-caption font-medium">
              {dayLabel(d)}
              {d === today && ' (오늘)'}
            </div>
            {shifts.length ? (
              <ul className="divide-y divide-line">
                {shifts.map((s) => (
                  <Row key={s.id} strong={s.staffId === staffId} left={`${name(s.staffId)}${s.staffId === staffId ? ' (나)' : ''}`} right={`${partName(data, s.partId)} ${rangeText(s.start, s.end)}`} />
                ))}
              </ul>
            ) : (
              <p className="px-4 py-3 text-sm text-muted">근무 없음</p>
            )}
          </Card>
        );
      })}
    </div>
  );
}

/** 공제 방식별로 보여줄 공제 항목. 금액은 서버 값이다 */
const DEDUCTION_ITEMS: Record<'BUSINESS_3_3' | 'INSURANCE_4', [keyof NonNullable<PortalPayslip['deductions']>, string][]> = {
  BUSINESS_3_3: [['incomeTax', '소득세'], ['localIncomeTax', '지방소득세']],
  INSURANCE_4: [['nationalPension', '국민연금'], ['healthInsurance', '건강보험'], ['longTermCare', '장기요양'], ['employmentInsurance', '고용보험']],
};

/** 급여 명세서 탭: 확정된 근무표가 있는 달을 골라 지급·공제·실지급액을 본다 */
function Payslips({ code }: { code: string }) {
  const months = useQuery({ queryKey: ['portal', code, 'payslips'], queryFn: () => portal.payslipMonths(code), retry: false });
  const [picked, setPicked] = useState<string>();
  const list = months.data?.months ?? [];
  const ym = picked && list.includes(picked) ? picked : list[0];
  const slip = useQuery({ queryKey: ['portal', code, 'payslips', ym], queryFn: () => portal.payslip(code, ym!), enabled: !!ym, retry: false });
  if (!months.data) return <QueryState queries={[months]} />;
  if (!list.length) return <Card className="p-6 text-sm text-muted">확정된 근무표에 내 근무가 아직 없습니다. 사장님이 확정하면 여기에 나옵니다.</Card>;
  return (
    <div className="space-y-3">
      {list.length > 1 && <Chips value={ym!} onChange={setPicked} options={list.map((m) => ({ value: m, label: monthLabel(`${m}-01`) }))} />}
      {slip.data ? <Payslip p={slip.data} /> : <QueryState queries={[slip]} />}
    </div>
  );
}

function Payslip({ p }: { p: PortalPayslip }) {
  const type = p.deductionType ?? 'NONE';
  const items = type === 'NONE' ? [] : DEDUCTION_ITEMS[type];
  const head = (t: string) => <div className="border-b border-line px-4 py-2 text-caption font-medium">{t}</div>;
  return (
    <>
      <Card>
        <div className="px-4 py-3">
          <div className="text-caption text-muted">
            {monthLabel(`${p.month}-01`)} · {[p.storeName, p.branch].filter(Boolean).join(' ')}
          </div>
          <div className="mt-1 text-caption text-muted">{p.name} 님 실지급액</div>
          <div className="text-title font-bold tabular-nums">{won(p.netPay ?? p.totalPay)}</div>
        </div>
      </Card>
      <Card>
        {head('근무')}
        <ul className="divide-y divide-line">
          <Row left="시급" right={won(p.hourlyWage)} />
          <Row left="근무일수" right={`${p.workDays}일`} />
          <Row left="근무시간" right={`${Math.round(p.workHours * 100) / 100}시간`} />
        </ul>
      </Card>
      <Card>
        {head('지급 항목')}
        <ul className="divide-y divide-line">
          <Row left="기본급" right={won(p.basePay)} />
          <Row left="주휴수당" right={won(p.weeklyHolidayPay)} />
          {p.overtimePremium > 0 && <Row left="연장 가산" right={won(p.overtimePremium)} />}
          {p.nightPremium > 0 && <Row left="야간 가산" right={won(p.nightPremium)} />}
          <Row strong left="지급 합계" right={won(p.totalPay)} />
        </ul>
      </Card>
      <Card>
        {head(`공제 항목 · ${DEDUCTION_LABELS[type]}`)}
        {type === 'NONE' ? (
          <p className="px-4 py-3 text-sm text-muted">공제 없음(사장님이 공제 방식을 정하지 않았어요)</p>
        ) : (
          <ul className="divide-y divide-line">
            {items.map(([k, label]) => (
              <Row key={k} left={label} right={won(p.deductions?.[k] ?? 0)} />
            ))}
            <Row strong left="공제 합계" right={won(p.deductions?.total ?? 0)} />
          </ul>
        )}
      </Card>
      {(p.notes ?? []).map((n) => (
        <p key={n} className="px-1 text-micro text-muted">{n}</p>
      ))}
    </>
  );
}

function Availability({ code, me, dirtyRef }: { code: string; me: PortalMe; dirtyRef: MutableRefObject<boolean> }) {
  const qc = useQueryClient();
  const today = ymd(new Date());
  const fullTime = me.staff.employmentType === 'FULL_TIME';
  // 무엇을 고치는가: ''는 기본 표(매달 같게), 'YYYY-MM'은 그 달만의 표
  const [target, setTarget] = useState('');
  const months = [0, 1, 2].map((i) => addMonths(monthOf(today), i).slice(0, 7));
  const monthName = (m: string) => `${Number(m.slice(5))}월`;
  const own = (m: string) => me.staff.monthParts?.[m];
  // 그 달 표가 아직 없으면 기본 표에서 시작한다
  const tableOf = (staff: PortalMe['staff'], m: string) => Array.from({ length: 7 }, (_, d) => ((m && staff.monthParts?.[m]) || staff.availableParts)[d] ?? []);
  const [parts, setParts] = useState(() => tableOf(me.staff, ''));
  const [daysOff, setDaysOff] = useState(() => (me.staff.daysOff ?? []).filter((d) => d >= today));
  const [newOff, setNewOff] = useState('');
  const submit = useMutation({
    mutationFn: () => portal.submit(code, { availableParts: parts, daysOff, ...(target && { month: target }) }),
    onSuccess: (next) => qc.setQueryData(['portal', code, 'me'], next),
  });
  const revert = useMutation({
    mutationFn: () => portal.removeMonth(code, target),
    onSuccess: (next) => {
      qc.setQueryData(['portal', code, 'me'], next);
      submit.reset();
      setParts(tableOf(next.staff, ''));
    },
  });
  const norm = (t: string[][]) => JSON.stringify(t.map((row) => [...row].sort()));
  const partsDirty = norm(parts) !== norm(tableOf(me.staff, target));
  const dirty = partsDirty || daysOff.join() !== (me.staff.daysOff ?? []).filter((d) => d >= today).sort().join();
  // 탭을 옮기거나(Home 이 묻는다) 새로 고칠 때 제출 안 한 변경을 말없이 버리지 않는다
  useEffect(() => {
    dirtyRef.current = dirty;
    if (!dirty) return;
    const warn = (e: BeforeUnloadEvent) => {
      e.preventDefault();
      e.returnValue = '';
    };
    window.addEventListener('beforeunload', warn);
    return () => {
      dirtyRef.current = false;
      window.removeEventListener('beforeunload', warn);
    };
  }, [dirty, dirtyRef]);
  const pick = (m: string) => {
    if (m === target) return;
    // 달을 바꿔도 쉬는 날은 그대로라 표만 본다
    if (partsDirty && !window.confirm(DISCARD)) return;
    submit.reset();
    revert.reset();
    setTarget(m);
    setParts(tableOf(me.staff, m));
  };
  const toggle = (d: number, id: string) => {
    submit.reset();
    setParts((rows) => rows.map((row, i) => (i !== d ? row : row.includes(id) ? row.filter((x) => x !== id) : [...row, id])));
  };
  const addOff = () => {
    if (!newOff) return;
    submit.reset();
    setDaysOff((list) => [...new Set([...list, newOff])].sort());
    setNewOff('');
  };
  const submitted = me.staff.availabilitySubmittedAt;

  return (
    <div className="space-y-5">
      {fullTime ? (
        <Card className="p-4 text-sm text-muted">근무 요일과 시간은 사장님이 정해 둔 고정 근무를 따릅니다. 쉬어야 하는 날만 아래에 적어 주세요.</Card>
      ) : !me.parts.length ? (
        <Card className="p-4 text-sm text-muted">매장에 근무 파트가 아직 없습니다.</Card>
      ) : (
        <section>
          <h2 className="mb-2 text-sm font-bold">일할 수 있는 요일·파트</h2>
          <Chips
            value={target}
            onChange={pick}
            options={[{ value: '', label: '기본(매달 같게)' }, ...months.map((m) => ({ value: m, label: own(m) ? `${monthName(m)} · 따로` : monthName(m) }))]}
          />
          <p className="mb-3 mt-2 text-caption text-muted">
            {!target
              ? '가능한 칸을 모두 눌러 주세요. 고른 칸 안에서 필요한 만큼만 배치됩니다.'
              : own(target)
                ? `${monthName(target)}에는 이 표만 씁니다. 다른 달은 기본 표 그대로입니다.`
                : `${monthName(target)}만의 표가 아직 없어 기본 표를 보여 줍니다. 고쳐서 제출하면 ${monthName(target)}에만 쓰는 표가 생기고, 기본 표는 바뀌지 않습니다.`}
          </p>
          <div className="grid items-center gap-1" style={{ gridTemplateColumns: 'minmax(64px, max-content) repeat(7, minmax(0, 1fr))' }}>
            <span />
            {DAY_LABELS.map((d) => (
              <span key={d} className="text-center text-xs text-muted">
                {d}
              </span>
            ))}
            {me.parts.map((p) => (
              <div key={p.id} className="contents">
                <span className="pr-2 text-xs leading-tight">
                  <span className="font-medium">{p.name}</span>
                  <br />
                  <span className="text-micro text-muted">
                    {rangeText(p.start, p.end)}
                  </span>
                </span>
                {DAY_LABELS.map((d, di) => {
                  const on = parts[di].includes(p.id);
                  return (
                    <button
                      key={d}
                      type="button"
                      onClick={() => toggle(di, p.id)}
                      aria-label={`${d} ${p.name}`}
                      aria-pressed={on}
                      className={cx('grid h-11 place-items-center rounded-md', on ? 'bg-ink text-white' : 'bg-brand-subtle text-muted')}
                    >
                      {on && <Icon name="check" size={16} />}
                    </button>
                  );
                })}
              </div>
            ))}
          </div>
          {target && own(target) && (
            <Button type="button" size="sm" className="mt-3 min-h-11" disabled={revert.isPending} onClick={() => revert.mutate()}>
              기본으로 되돌리기
            </Button>
          )}
        </section>
      )}

      <section>
        <h2 className="mb-1 text-sm font-bold">쉬어야 하는 날</h2>
        <p className="mb-3 text-caption text-muted">이 날짜에는 근무를 배치하지 않습니다.</p>
        <div className="flex items-center gap-2">
          <input type="date" min={today} aria-label="쉬는 날짜" className={cx(inputBase, 'flex-1')} value={newOff} onChange={(e) => setNewOff(e.target.value)} />
          <Button type="button" onClick={addOff} disabled={!newOff || newOff < today}>
            추가
          </Button>
        </div>
        {daysOff.length > 0 && (
          <ul className="mt-3 flex flex-wrap gap-1.5">
            {daysOff.map((d) => (
              <li key={d} className="flex items-center rounded-control bg-brand-subtle pl-3 text-caption tabular-nums">
                {dayLabel(d)}
                <button
                  type="button"
                  onClick={() => {
                    submit.reset();
                    setDaysOff((list) => list.filter((x) => x !== d));
                  }}
                  className="grid size-11 place-items-center text-muted"
                  aria-label={`${d} 삭제`}
                >
                  <Icon name="x" size={14} />
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>

      {(submit.error ?? revert.error) && (
        <p role="alert" className="text-sm text-danger">
          {(submit.error ?? revert.error)!.message}
        </p>
      )}
      <Button
        variant="primary"
        className="w-full"
        onClick={() => {
          revert.reset();
          submit.mutate();
        }}
        disabled={submit.isPending}
      >
        {submit.isPending ? '보내는 중…' : target && !fullTime ? `${monthName(target)} 표 제출` : submitted ? '다시 제출' : '제출'}
      </Button>
      <p role="status" className="text-center text-caption text-muted">
        {revert.isSuccess ? `${monthName(target)}은 다시 기본 표를 따릅니다.` : submit.isSuccess ? '제출했습니다. 사장님 화면에 바로 반영됩니다.' : submitted ? `마지막 제출 ${submitted.slice(0, 16).replace('T', ' ')}` : '아직 제출하지 않았습니다.'}
      </p>
    </div>
  );
}
