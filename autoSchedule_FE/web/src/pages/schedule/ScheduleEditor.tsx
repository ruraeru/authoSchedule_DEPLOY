import { useMutation, useQueryClient } from '@tanstack/react-query';
import { toPng } from 'html-to-image';
import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import ShareLink from '../../components/ShareLink';
import { Link, useBlocker, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { api } from '../../api';
import { ApiError } from '../../api/errors';
import { keys, useReport, useSchedule, useAllStaff, useSchedules, useStore } from '../../api/queries';
import Icon from '../../components/Icon';
import PageHeader from '../../components/PageHeader';
import type { Schedule } from '../../types';
import { Badge, Button, Card, cx, ErrorState, Loading, Modal, Segmented } from '../../components/ui';
import { autoFill } from '../../lib/autofill';
import { errorsByShift } from '../../lib/issues';
import { staffFor } from '../../lib/rules';
import { addMonths, datesBetween, hours, md, monthLabel, weeksOf, won } from '../../lib/time';
import { useValidation } from '../../lib/useValidation';
import { useEditor } from '../../store/editor';
import DayView from './DayView';
import MonthView from './MonthView';
import AttendanceDialog from './AttendanceDialog';
import PayrollDialog from './PayrollDialog';
import PartView from './PartView';
import PersonView from './PersonView';
import ShiftDialog, { type DialogTarget } from './ShiftDialog';
import WeekListView from './WeekListView';

type View = 'month' | 'part' | 'person' | 'week' | 'day';

export default function ScheduleEditor() {
  const id = Number(useParams().id);
  const [params, setParams] = useSearchParams();
  // 좁은 화면(하단 탭 레이아웃)에서는 주간 표가 가로로 넘치므로 주간 목록 보기부터 연다
  const view = (params.get('view') as View) || (window.matchMedia('(min-width: 1024px)').matches ? 'person' : 'week');
  const qc = useQueryClient();

  const { data: store } = useStore();
  const { data: allStaff } = useAllStaff();
  const { data: loaded, error, refetch, isFetching } = useSchedule(id);
  const { data: all } = useSchedules();
  const navigate = useNavigate();
  const { draft, dirty, past, future, load, sync, edit, undo, redo, markSaved } = useEditor();
  const { data: report } = useReport(id);
  const staff = useMemo(() => allStaff && staffFor(allStaff, draft), [allStaff, draft]);
  // 법정 최저임금은 근무표 달 기준(리포트)을 우선한다
  const v = useValidation(draft, staff, store, report?.minimumWage);
  const [dialog, setDialog] = useState<DialogTarget | null>(null);
  const exportRef = useRef<HTMLDivElement>(null);
  const shareRef = useRef<HTMLDivElement>(null);
  /** 저장할 이미지 파일 이름. 값이 있는 동안 화면 밖에 표를 그려서 찍는다 */
  const [exportName, setExportName] = useState<string | null>(null);
  const [exportError, setExportError] = useState<string | null>(null);

  // 좁은 화면에서는 보이는 표가 잘리고 목록·일간 보기에는 표가 없어서, 고정 너비로 따로 그린 표를 찍는다
  useEffect(() => {
    if (!exportName || !exportRef.current) return;
    toPng(exportRef.current, { backgroundColor: '#ffffff', pixelRatio: 2 })
      .then(
        (url) => {
          const a = document.createElement('a');
          a.href = url;
          a.download = exportName;
          a.click();
        },
        () => setExportError('이미지를 저장하지 못했습니다. 잠시 후 다시 시도해 주세요.'),
      )
      .finally(() => setExportName(null));
  }, [exportName]);

  useEffect(() => {
    if (loaded) sync(loaded);
    // 서버 데이터가 바뀔 때만 맞춘다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [loaded]);

  // 저장하지 않은 변경이 있으면 앱 안 이동(다른 근무표, 사이드바 등)도 확인한다. 쿼리만 바뀌는 이동(보기·주 전환)은 통과
  const blocker = useBlocker(({ currentLocation, nextLocation }) => useEditor.getState().dirty && currentLocation.pathname !== nextLocation.pathname);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (!(e.metaKey || e.ctrlKey) || e.key.toLowerCase() !== 'z') return;
      if ((e.target as HTMLElement).closest('input, select, textarea')) return;
      e.preventDefault();
      if (e.shiftKey) redo();
      else undo();
    };
    const onUnload = (e: BeforeUnloadEvent) => {
      if (useEditor.getState().dirty) e.preventDefault();
    };
    window.addEventListener('keydown', onKey);
    window.addEventListener('beforeunload', onUnload);
    return () => {
      window.removeEventListener('keydown', onKey);
      window.removeEventListener('beforeunload', onUnload);
    };
  }, [undo, redo]);

  // 요청을 보낸 시점의 내용을 같이 돌려줘서, 그 사이 고친 편집을 덮어쓰지 않게 한다
  const afterSave = ({ sent, server }: { sent: Pick<Schedule, 'shifts' | 'leaves'>; server: Schedule }) => {
    markSaved(sent, server);
    qc.setQueryData(keys.schedule(id), server);
    qc.invalidateQueries({ queryKey: keys.schedules, exact: true });
    qc.invalidateQueries({ queryKey: keys.report(id) });
  };
  const snapshot = () => {
    const d = useEditor.getState().draft!;
    return { shifts: d.shifts, leaves: d.leaves, version: d.version };
  };
  const save = useMutation({
    mutationFn: async () => {
      const sent = snapshot();
      return { sent, server: await api.saveSchedule(id, sent) };
    },
    onSuccess: afterSave,
  });
  const confirm = useMutation({
    mutationFn: async () => {
      const sent = snapshot();
      if (useEditor.getState().dirty) await api.saveSchedule(id, sent);
      return { sent, server: await api.confirmSchedule(id) };
    },
    onSuccess: afterSave,
  });
  // 확정하면 아래에 생기는 알바생 링크 카드로 데려간다
  useEffect(() => {
    if (confirm.isSuccess) shareRef.current?.scrollIntoView({ behavior: 'smooth', block: 'center' });
  }, [confirm.isSuccess]);
  // 다른 달로 옮기면 "확정했습니다" 문구를 남기지 않는다
  useEffect(() => confirm.reset(), [id]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => save.reset(), [id]); // eslint-disable-line react-hooks/exhaustive-deps
  // 확정본을 고쳐 저장한 직후에만: 근무가 바뀐 사람 수
  const changedWorkers = (!dirty && save.data?.server.changedWorkers) || 0;
  const saveTemplate = useMutation({
    mutationFn: async ({ weekStart, label }: { weekStart: string; label: string }) => {
      const name = window.prompt(`템플릿 이름 (${label}의 요일별 근무를 저장합니다)`, `${monthLabel(draft!.periodStart)} 기본`)?.trim();
      if (!name) return null;
      if (useEditor.getState().dirty) await save.mutateAsync();
      return { name: (await api.saveTemplate(name, id, weekStart)).name, label };
    },
    onSuccess: (t) => t && qc.invalidateQueries({ queryKey: keys.templates }),
  });
  useEffect(() => saveTemplate.reset(), [id]); // eslint-disable-line react-hooks/exhaustive-deps
  const regenerate = useMutation({
    mutationFn: () => api.generateSchedule({ periodStart: draft!.periodStart, weeklyHolidayPay: draft!.policy.weeklyHolidayPay, priority: draft!.policy.priority, engine: draft!.engine ?? 'RULE' }),
    onSuccess: (s) => {
      useEditor.setState({ dirty: false }); // 확인 창에서 이미 알렸으니 이동 확인을 또 띄우지 않는다
      // AI는 서버가 뒤에서 만든다: 목록으로 가서 진행 상황을 본다
      if ('state' in s) {
        qc.setQueryData(keys.generation, s);
        return navigate('/schedules');
      }
      qc.invalidateQueries({ queryKey: keys.schedules });
      navigate(`/schedules/${s.id}`);
    },
  });
  const remove = useMutation({
    mutationFn: () => api.deleteSchedule(id),
    onSuccess: () => {
      qc.removeQueries({ queryKey: keys.schedule(id) });
      qc.invalidateQueries({ queryKey: keys.schedules });
      useEditor.setState({ dirty: false });
      navigate('/schedules', { replace: true });
    },
  });

  // 편집 중인 초안이 있으면 배경 새로고침이 실패해도 화면을 지키고 아래 배너로만 알린다
  if (error && draft?.id !== id) return <ErrorState message={`근무표를 불러오지 못했습니다: ${error.message}`} busy={isFetching} onRetry={() => refetch()} />;
  if (!draft || draft.id !== id || !staff || !store || !v) return <Loading />;

  const weeks = weeksOf(datesBetween(draft.periodStart, draft.periodEnd));
  const paramDate = params.get('date');
  const byDate = weeks.findIndex((w) => paramDate && w.includes(paramDate));
  const wi = byDate >= 0 ? byDate : Math.min(Number(params.get('week')) || 0, weeks.length - 1);
  const week = weeks[wi];
  const dates = week.filter((d): d is string => d !== null);
  const date = paramDate && dates.includes(paramDate) ? paramDate : dates[0];
  const setView = (next: View, d?: string) => setParams((p) => {
    p.set('view', next);
    if (d) p.set('date', d);
    return p;
  });
  const setWeek = (i: number) => setParams((p) => {
    p.set('week', String(i));
    p.delete('date');
    return p;
  });
  // 전월·익월 근무표. 한 달에 여럿이면(확정본 + 작성 중) 최근 것
  const monthSchedule = (n: number) =>
    all?.filter((s) => s.periodStart === addMonths(draft.periodStart, n)).sort((a, b) => b.id - a.id)[0];
  const goMonth = (n: number) => {
    const to = monthSchedule(n);
    if (!to) return;
    navigate(`/schedules/${to.id}?view=${view}`);
  };
  const problems = errorsByShift(v.issues);
  // 필요 인원에 못 미치는 날: 표 머리와 날짜 버튼에 표시한다
  const shortDates = new Set(v.issues.filter((i) => i.ruleId === 'S-01').map((i) => i.date));
  const fullCount = staff.filter((s) => s.employmentType === 'FULL_TIME').length;

  const weekLabel = `${wi + 1}주차 ${md(dates[0])}–${md(dates[dates.length - 1])}`;
  // 템플릿은 보고 있는 주를 저장한다. 한 달 보기이거나 7일이 다 이 달이 아닌 주(서버가 받지 않는다)면 첫 온전한 주
  const ti = view !== 'month' && dates.length === 7 ? wi : weeks.findIndex((w) => w.every(Boolean));
  const templateWeek = { weekStart: weeks[ti][0]!, label: `${ti === wi ? '' : '첫 온전한 주인 '}${ti + 1}주차 ${md(weeks[ti][0]!)}–${md(weeks[ti][6]!)}` };
  // 다시 생성하면 같은 달의 작성 중 근무표(이 근무표일 수도 있다)가 새 근무표로 바뀐다. 확정된 건 남는다
  const replaced = draft.status !== 'CONFIRMED' ? draft : all?.find((s) => s.periodStart === draft.periodStart && s.status !== 'CONFIRMED');
  const exportPng = () => {
    setExportError(null);
    setExportName(`근무표_${draft.periodStart.slice(0, 7)}${view === 'month' ? '' : `_${wi + 1}주차`}.png`);
  };
  // 한 달·인원별은 보던 그대로, 목록·일간 보기에서는 파트별 주간 표를 그린다
  const grid = (which: View) =>
    which === 'month' ? (
      <MonthView schedule={draft} staff={staff} store={store} short={shortDates} onDate={(d) => setView('day', d)} />
    ) : which === 'person' ? (
      <PersonView schedule={draft} staff={staff} store={store} v={v} problems={problems} dates={week} short={shortDates} onOpen={setDialog} />
    ) : (
      <PartView schedule={draft} staff={staff} store={store} problems={problems} dates={week} short={shortDates} onOpen={setDialog} />
    );
  const errors = [save.error, confirm.error, saveTemplate.error, remove.error, regenerate.error].filter((e): e is Error => !!e);
  // 다른 기기·탭에서 먼저 저장해 버전이 어긋난 경우에만 최신본을 불러올 수 있게 한다.
  // 근무 겹침 같은 검증 오류도 409라 문장으로 가른다(백엔드 `ApiExceptionHandler.STALE_SCHEDULE`과 앞부분이 같아야 한다)
  const conflict = [save.error, confirm.error].some((e) => e instanceof ApiError && e.status === 409 && e.message.startsWith('다른 곳에서 수정된 근무표'));
  const reloadLatest = async () => {
    const { data } = await refetch();
    if (data) load(data);
    save.reset();
    confirm.reset();
  };

  return (
    <div>
      <PageHeader
        title={
          <span className="flex items-center gap-1">
            {([-1, 1] as const).map((n) => (
              <button
                key={n}
                onClick={() => goMonth(n)}
                disabled={!monthSchedule(n)}
                aria-label={n < 0 ? '전월 근무표' : '익월 근무표'}
                title={monthSchedule(n) ? monthLabel(addMonths(draft.periodStart, n)) : `${monthLabel(addMonths(draft.periodStart, n))} 근무표 없음`}
                className={cx('grid size-8 place-items-center rounded-full text-ink hover:bg-bg disabled:opacity-30 disabled:hover:bg-transparent', n > 0 && 'order-last')}
              >
                <Icon name={n < 0 ? 'chevron-left' : 'chevron-right'} size={20} />
              </button>
            ))}
            <span>{monthLabel(draft.periodStart)} 근무표</span>
          </span>
        }
        badges={
          <>
            {draft.status === 'CONFIRMED' && <Badge tone="success">확정됨</Badge>}
            {v.tentativeCount > 0 && <Badge tone="danger">미정 {v.tentativeCount}건</Badge>}
            {dirty && <Badge>저장 안 됨</Badge>}
          </>
        }
        sub={`${draft.periodStart.replaceAll('-', '.')} – ${md(draft.periodEnd)} · 직원 ${fullCount}명(유동 근무) · 알바생 ${staff.length - fullCount}명(파트 근무)`}
        actions={
          <>
            <Segmented<View>
              value={view}
              onChange={(next) => setView(next)}
              options={[
                { value: 'month', label: '한 달' },
                { value: 'part', label: '파트별' },
                { value: 'person', label: '인원별' },
                { value: 'week', label: '주간' },
                { value: 'day', label: '일간' },
              ]}
            />
            <Button
              onClick={() =>
                edit((d) => {
                  d.shifts = autoFill(store, staff, datesBetween(d.periodStart, d.periodEnd), d.shifts, d.leaves, () => crypto.randomUUID());
                })
              }
              disabled={draft.status === 'CONFIRMED'}
              title="이미 넣은 근무는 두고, 직원 고정 근무와 알바생이 가능한 파트로 고른 칸을 전부 채웁니다. 필요 인원은 따지지 않습니다 (실행 취소 가능)"
            >
              <span className="max-sm:hidden">고정 근무</span>채우기
            </Button>
            <Button variant="ghost" size="sm" onClick={undo} disabled={!past.length} title="실행 취소 (⌘Z)" aria-label="실행 취소" className="w-8 px-0">
              <Icon name="undo" size={18} />
            </Button>
            <Button variant="ghost" size="sm" onClick={redo} disabled={!future.length} title="다시 실행 (⇧⌘Z)" aria-label="다시 실행" className="w-8 px-0">
              <Icon name="redo" size={18} />
            </Button>
            <Button onClick={() => save.mutate()} disabled={!dirty || save.isPending}>
              {save.isPending ? '저장 중…' : '저장'}
            </Button>
            <Button
              variant="primary"
              onClick={() => window.confirm('확정하면 알바생 링크에서 이 근무표가 보입니다. 확정할까요?') && confirm.mutate()}
              disabled={!v.canConfirm || confirm.isPending || draft.status === 'CONFIRMED'}
              title={v.canConfirm ? '확정하면 알바생 링크에서 이 근무표가 보입니다' : '시간 미정을 먼저 해결하세요'}
            >
              확정하기
            </Button>
          </>
        }
      />

      {error && (
        <p role="alert" className="mb-3 flex flex-wrap items-center gap-2 rounded-control bg-danger-subtle px-4 py-3 text-sm text-danger">
          최신 근무표를 불러오지 못했습니다. 편집한 내용은 그대로 있습니다. ({error.message})
          <Button size="sm" onClick={() => refetch()} disabled={isFetching}>
            다시 시도
          </Button>
        </p>
      )}

      {changedWorkers > 0 && (
        <p role="status" className="mb-3 rounded-control bg-success-subtle px-4 py-3 text-sm text-success">
          {changedWorkers}명의 근무가 바뀌었습니다. 알바생 링크에 변경 내역이 표시됩니다.
        </p>
      )}

      <div className={cx('mb-4 overflow-x-auto', view === 'month' && 'hidden')}>
        <Segmented<string>
          value={String(wi)}
          onChange={(i) => setWeek(Number(i))}
          options={weeks.map((w, i) => {
            const days = w.filter((d): d is string => d !== null);
            return { value: String(i), label: `${i + 1}주차 · ${md(days[0])}–${md(days[days.length - 1])}` };
          })}
        />
      </div>

      {/* 옆 패널(집계·리포트·작업)은 일간 보기에서도 보인다 */}
      <div className="grid grid-cols-1 gap-4 min-[1760px]:grid-cols-[1fr_320px]">
        {view === 'day' ? (
          <div className="min-w-0">
          <DayView schedule={draft} staff={staff} store={store} problems={problems} dates={dates} date={date} short={shortDates} onDate={(d) => setView('day', d)} onOpen={setDialog} />
          </div>
        ) : view === 'week' ? (
          <div className="min-w-0">
            <WeekListView schedule={draft} staff={staff} store={store} problems={problems} dates={dates} short={shortDates} onOpen={setDialog} />
          </div>
        ) : (
          <div className="min-w-0">
            <Card className="overflow-x-auto">
              <div className="bg-surface">{grid(view)}</div>
            </Card>
            <Legend />
          </div>
        )}
          <SidePanel
            key={id}
            id={id}
            dirty={dirty}
            comment={draft.aiComment}
            engine={draft.engine}
            fallbackWage={store.minimumWage}
            storeName={store.name}
            actions={
              <div className="flex flex-col gap-2">
                <div className="flex gap-2">
                  <Button size="sm" className="flex-1" onClick={exportPng} disabled={!!exportName} title={view === 'month' ? '한 달 근무표를 이미지로 저장합니다' : `${weekLabel} 근무표를 이미지로 저장합니다`}>
                    {exportName ? '저장 중…' : '이미지 저장'}
                  </Button>
                  <Button size="sm" className="flex-1" onClick={() => saveTemplate.mutate(templateWeek)} disabled={saveTemplate.isPending} title={`${templateWeek.label}의 요일별 근무를 템플릿으로 저장합니다`}>
                    템플릿으로 저장
                  </Button>
                </div>
                {draft.source === 'AI' && (
                  <Button
                    size="sm"
                    disabled={regenerate.isPending}
                    onClick={() =>
                      window.confirm(
                        `같은 기간·정책으로 새 초안 근무표를 만듭니다. ${
                          replaced === draft
                            ? `지금 보고 있는 작성 중 근무표(근무 ${draft.shifts.length}건)는 지워지고 새 근무표로 바뀝니다.`
                            : `지금 근무표는 저장된 내용 그대로 남지만, 저장하지 않은 변경 사항은 사라집니다.${replaced ? ` ${monthLabel(draft.periodStart)}의 다른 작성 중 근무표(근무 ${replaced.shifts.length}건)는 지워집니다.` : ''}`
                        }${draft.engine === 'AI' ? ' 1~3분 걸립니다.' : ''} 진행할까요?`,
                      ) && regenerate.mutate()
                    }
                  >
                    {regenerate.isPending ? '생성 중…' : '다시 생성'}
                  </Button>
                )}
                <Button
                  size="sm"
                  variant="danger"
                  disabled={remove.isPending}
                  onClick={() =>
                    window.confirm(
                      `${monthLabel(draft.periodStart)} 근무표를 삭제할까요?${draft.status === 'CONFIRMED' ? ' 확정된 근무표입니다.' : ''}${dirty ? ' 저장하지 않은 변경도 사라집니다.' : ''} 되돌릴 수 없습니다.`,
                    ) && remove.mutate()
                  }
                >
                  근무표 삭제
                </Button>
              </div>
            }
          />
      </div>

      {exportName && (
        <div aria-hidden {...{ inert: '' }} className="pointer-events-none fixed top-0 left-[-10000px]">
          <div ref={exportRef} className="w-[1100px] bg-surface">
            <p className="px-4 py-3 text-sm font-bold">
              {store.name} · {monthLabel(draft.periodStart)}
              {view !== 'month' && ` ${weekLabel}`}
            </p>
            {grid(view)}
          </div>
        </div>
      )}
      {dialog && <ShiftDialog target={dialog} staff={staff} store={store} onClose={() => setDialog(null)} />}
      {blocker.state === 'blocked' && (
        <Modal
          title="저장하지 않은 변경"
          onClose={() => blocker.reset()}
          footer={
            <>
              <Button onClick={() => blocker.reset()}>머무르기</Button>
              <Button
                variant="danger"
                onClick={() => {
                  useEditor.setState({ dirty: false });
                  blocker.proceed();
                }}
              >
                변경 버리고 이동
              </Button>
            </>
          }
        >
          <p className="text-sm">저장하지 않은 변경 사항이 사라집니다. 이동할까요?</p>
        </Modal>
      )}
      {saveTemplate.data && (
        <p role="status" className="mt-3 rounded-control bg-success-subtle px-4 py-3 text-sm text-success">
          '{saveTemplate.data.name}' 템플릿을 저장했습니다. ({saveTemplate.data.label}) <Link to="/templates" className="underline underline-offset-2">템플릿 보기</Link>
        </p>
      )}
      {(errors.length > 0 || exportError) && (
        <div role="alert" className="mt-3 flex flex-wrap items-center gap-2 text-sm text-danger">
          <p>{errors[0]?.message ?? exportError}</p>
          {conflict && (
            <Button size="sm" onClick={reloadLatest}>
              최신 근무표 불러오기 (내 변경 사항은 사라집니다)
            </Button>
          )}
        </div>
      )}
      {draft.status === 'CONFIRMED' && (
        <div ref={shareRef} className="mt-3 space-y-3">
          <p className="text-sm text-muted">
            {confirm.isSuccess ? '확정했습니다. 이제 알바생 링크에서 이 근무표가 보입니다.' : '확정된 근무표입니다.'} 수정 후 저장하면 근무가 바뀐 사람의 알바생 링크에 변경 내역이 표시됩니다. <Link to="/schedules" className="underline underline-offset-2">목록으로</Link>
          </p>
          <ShareLink code={store.shareCode} storeName={store.name} title="알바생에게 공유" />
        </div>
      )}
    </div>
  );
}

function Legend() {
  const items: [string, string][] = [
    ['bg-open-bg', '오픈'],
    ['bg-middle-bg', '미들'],
    ['bg-close-bg', '마감'],
    ['bg-staff-bg', '직원 근무'],
    ['border-[1.5px] border-dashed border-staff', '시간 미정'],
    ['bg-brand-subtle', '연차·휴무'],
  ];
  return (
    <div className="mt-3 flex flex-wrap items-center justify-between gap-3 text-xs text-muted">
      <div className="flex flex-wrap gap-4">
        {items.map(([c, l]) => (
          <span key={l} className="flex items-center gap-1.5">
            <span className={cx('size-3 rounded', c)} />
            {l}
          </span>
        ))}
      </div>
      <span>블록 드래그로 이동 · 빈 칸 클릭으로 추가</span>
    </div>
  );
}

function SidePanel({ id, dirty, comment, engine, fallbackWage, storeName, actions }: { id: number; dirty: boolean; comment: string; engine?: Schedule['engine']; fallbackWage: number; storeName: string; actions: ReactNode }) {
  const { data: r, error, isPending } = useReport(id);
  const [payroll, setPayroll] = useState(false);
  const [attendance, setAttendance] = useState(false);
  const row = (label: string, n: number) => (
    <div className="flex justify-between">
      <span className="text-muted">{label}</span>
      <span>{won(n)}</span>
    </div>
  );
  const below = r?.belowMinimumWage ?? [];
  // 칸 수를 너비에 맞춘다(카드 최소 340px): 빈 칸을 남기지 않고 높이도 늘리지 않는다. 옆 열(320px)에서는 한 줄이 된다
  return (
    <aside className="grid max-w-5xl grid-cols-[repeat(auto-fit,minmax(min(100%,340px),1fr))] content-start items-start gap-4">
      <Card className="p-4 text-caption">
        <h3 className="text-sm font-bold">인건비</h3>
        {dirty && <p className="mt-1.5 text-micro text-muted">마지막으로 저장한 근무표 기준입니다. 저장하면 다시 계산됩니다.</p>}
        {isPending ? (
          <p className="mt-2 text-muted">불러오는 중…</p>
        ) : error ? (
          <p className="mt-2 text-danger">{error.message}</p>
        ) : (
          <div className="mt-2 space-y-1">
            <div className="pb-1">
              <div className="text-muted">총 근무시간</div>
              <div className="text-lg font-bold">{hours(r.summary.totalWorkHours * 60)}</div>
            </div>
            {row('기본급', r.summary.basePay)}
            {row('주휴수당', r.summary.weeklyHolidayPay)}
            {r.premiumApplied && row('연장 가산', r.summary.overtimePremium)}
            {r.premiumApplied && row('야간 가산', r.summary.nightPremium)}
            <div className="flex justify-between border-t border-line pt-1 font-bold">
              <span>합계</span>
              <span>{won(r.summary.totalLaborCost)}</span>
            </div>
            {r.summary.totalDeductions != null && row('공제 합계', r.summary.totalDeductions)}
            {r.summary.totalNetPay != null && (
              <div className="flex justify-between font-bold">
                <span>실지급 합계</span>
                <span>{won(r.summary.totalNetPay)}</span>
              </div>
            )}
            {!!r.deductionUnset?.length && (
              <p className="pt-1 text-warning">
                공제 미설정 {r.deductionUnset.length}명: {r.deductionUnset.map((d) => d.name).join(', ')}{' '}
                <Link to="/staff" className="underline underline-offset-2">구성원에서 정하기</Link>
              </p>
            )}
            {r.summary.holidayPayTargets.length > 0 && (
              <p className="pt-1 text-muted">주휴수당 대상: {r.summary.holidayPayTargets.map((t) => t.name).join(', ')}</p>
            )}
            {below.length > 0 && (
              <p className="pt-1 text-warning">
                최저임금({(r.minimumWage ?? fallbackWage).toLocaleString()}원) 미만: {below.map((b) => b.name).join(', ')}
              </p>
            )}
            {r.warnings.map((w) => (
              <p key={w} className="text-muted">{w}</p>
            ))}
          </div>
        )}
        <div className="mt-4 flex flex-col gap-2">
          <Button size="sm" onClick={() => setPayroll(true)} disabled={!r} title="사람별 급여 표를 보고 CSV 파일로 내려받습니다">
            급여 내보내기
          </Button>
          <Button size="sm" onClick={() => setAttendance(true)} disabled={r?.status !== 'CONFIRMED'} title={r?.status === 'CONFIRMED' ? '알바생이 누른 출근·퇴근 시각을 보고 고칩니다' : '확정한 근무표만 출퇴근을 기록합니다'}>
            출퇴근 기록
          </Button>
          {actions}
        </div>
      </Card>
      {payroll && r && <PayrollDialog report={r} storeName={storeName} dirty={dirty} onClose={() => setPayroll(false)} />}
      {attendance && <AttendanceDialog scheduleId={id} storeName={storeName} onClose={() => setAttendance(false)} />}

      {comment && (
        <Card className="p-4">
          <h3 className="text-sm font-bold">{engine === 'RULE' ? '자동 생성 결과' : 'AI 브리핑'}</h3>
          <p className="mt-1.5 text-caption leading-relaxed break-words whitespace-pre-line text-muted">{comment}</p>
        </Card>
      )}
    </aside>
  );
}
