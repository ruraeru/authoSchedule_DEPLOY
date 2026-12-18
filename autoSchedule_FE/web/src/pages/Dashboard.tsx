import { useMemo } from 'react';
import { Link } from 'react-router-dom';
import { useAllStaff, useAttendanceToday, useCoverRequests, useSchedules, useStore } from '../api/queries';
import { attendanceLabel, attendanceWarn } from '../lib/attendance';
import { staffFor } from '../lib/rules';
import { currentSchedule } from '../lib/currentSchedule';
import CoverRequests from '../components/CoverRequests';
import PageHeader from '../components/PageHeader';
import StartGuide from '../components/StartGuide';
import TodayStrip from '../components/TodayStrip';
import { rangeText } from '../lib/shiftTime';
import { Avatar, Badge, buttonClass, Card, cx, QueryState, StatStrip } from '../components/ui';
import { DAY_LABELS, datesBetween, dayLabel, hours, md, monthLabel, shortRange, toMin, weeksOf, won, ymd } from '../lib/time';
import { useValidation } from '../lib/useValidation';

const PART_TONE: Record<string, string> = { open: 'bg-open-bg text-open', middle: 'bg-middle-bg text-middle', close: 'bg-close-bg text-close' };

export default function Dashboard() {
  const storeQ = useStore();
  const staffQ = useAllStaff();
  const schedulesQ = useSchedules();
  // 대타 요청은 못 불러와도 대시보드는 그린다
  const covers = useCoverRequests().data ?? [];
  // 출퇴근 기록도 마찬가지. 확정된 이번 달 근무표의 오늘 근무만 온다
  const attendance = useAttendanceToday().data ?? [];
  const [store, schedules] = [storeQ.data, schedulesQ.data];
  const current = schedules && currentSchedule(schedules, ymd(new Date()));
  const staff = useMemo(() => staffQ.data && staffFor(staffQ.data, current), [staffQ.data, current]);
  const v = useValidation(current, staff, store);

  if (!schedules || !staff || !store) return <QueryState queries={[storeQ, staffQ, schedulesQ]} />;

  const newButton = (
    <Link to="/schedules/new" className={buttonClass('primary')}>자동 생성</Link>
  );

  const guide = <StartGuide staff={staffQ.data ?? []} schedules={schedules} />;

  if (!current || !v)
    return (
      <div className="space-y-5">
        <PageHeader title="대시보드" actions={newButton} />
        {guide}
        <Card className="p-10 text-center text-sm text-muted">아직 근무표가 없습니다. 조건만 고르면 한 달 근무표를 바로 만들어 드려요.</Card>
      </div>
    );

  const fullTime = staff.filter((s) => s.employmentType === 'FULL_TIME');
  const now = new Date();
  const today = ymd(now);
  const dates = datesBetween(current.periodStart, current.periodEnd);
  // 오늘이 이 근무표 안이면 오늘, 아니면 근무표 첫날
  const day = dates.includes(today) ? today : dates[0];
  const dayShifts = current.shifts.filter((s) => s.date === day);
  const nowMin = day === today ? now.getHours() * 60 + now.getMinutes() : undefined;
  const working = nowMin === undefined ? [] : dayShifts.filter((s) => toMin(s.start) <= nowMin && nowMin < toMin(s.end)).map((s) => staff.find((p) => p.id === s.staffId)?.name);
  // 오늘이 든 주, 없으면 첫 온전한 주
  const weeks = weeksOf(dates);
  const week = weeks.find((w) => w.includes(today)) ?? weeks.find((w) => w.every(Boolean)) ?? weeks[0];
  const days = week.filter((d): d is string => d !== null);
  const t = current.totals;
  const violations = v.issues.filter((i) => i.severity === 'error').length;
  // 필요 인원에 못 미치는 날 수(S-01은 시간대마다 따로 나오므로 날짜로 묶는다)
  const notSubmitted = staff.filter((s) => s.employmentType === 'PART_TIME' && !s.availabilitySubmittedAt).length;
  const shortDays = new Set(v.issues.filter((i) => i.ruleId === 'S-01').map((i) => i.date)).size;

  return (
    <div className="space-y-5">
      <PageHeader
        title="대시보드"
        sub={`${monthLabel(current.periodStart)} 근무표 · ${current.status === 'CONFIRMED' ? '확정됨' : '작성 중'}${v.tentativeCount ? ` · 미정 ${v.tentativeCount}건` : ''}`}
        badges={
          <>
            {covers.length > 0 && <Badge tone="warning">대타 요청 {covers.length}건</Badge>}
            {violations > 0 && <Badge tone="danger">규칙 위반 {violations}건</Badge>}
            {shortDays > 0 && <Badge tone="warning">인원 부족 {shortDays}일</Badge>}
            {notSubmitted > 0 && (
              <Link to="/staff">
                <Badge>가능 시간 미제출 {notSubmitted}명</Badge>
              </Link>
            )}
          </>
        }
        actions={
          <>
            <Link to={`/schedules/${current.id}`} className={buttonClass()}>근무표 열기</Link>
            {newButton}
          </>
        }
      />

      <CoverRequests requests={covers} />

      {guide}

      <Card className="px-6 pt-5 pb-6">
        <div className="mb-5 flex items-center justify-between gap-3">
          <div>
            <h2 className="font-bold">
              {day === today ? '오늘' : '근무표 첫날'} · {dayLabel(day)}
            </h2>
            <p className="text-xs text-muted">
              {day !== today && '오늘은 이 근무표 기간이 아닙니다 · 첫날 '}
              {new Set(dayShifts.map((s) => s.staffId)).size}명 근무
              {nowMin !== undefined && ` · 지금 ${working.length ? `${working.join('·')} 근무 중` : '근무자 없음'}`}
            </p>
          </div>
          <Link to={`/schedules/${current.id}?view=day&date=${day}`} className={buttonClass('ghost', 'sm')}>일간 보기</Link>
        </div>
        <TodayStrip shifts={dayShifts} staff={staff} store={store} now={nowMin} />
        {attendance.length > 0 && (
          <div className="mt-5 border-t border-line pt-4">
            <h3 className="text-sm font-bold">오늘 출퇴근</h3>
            <ul className="mt-2 grid gap-x-6 gap-y-1.5 text-caption sm:grid-cols-2">
              {attendance.map((r) => (
                <li key={r.shiftId ?? `${r.staffId}|${r.start}`} className="flex items-center justify-between gap-2">
                  <span className="min-w-0 truncate">
                    <b className="font-medium">{r.staffName}</b>{' '}
                    <span className="tabular-nums text-muted">
                      {rangeText(r.start, r.end)}
                    </span>
                  </span>
                  {attendanceWarn(r) ? <Badge tone="danger">{attendanceLabel(r)}</Badge> : <span className="shrink-0 tabular-nums text-muted">{attendanceLabel(r)}</span>}
                </li>
              ))}
            </ul>
          </div>
        )}
      </Card>

      <StatStrip
        items={[
          { label: '이번 달 총 근무시간', value: t ? hours(t.totalWorkHours * 60) : '–', sub: `직원 ${fullTime.length}명 · 알바생 ${staff.length - fullTime.length}명` },
          { label: '예상 인건비', value: t ? won(t.totalLaborCost) : '–', sub: t && `주휴수당 ${won(t.weeklyHolidayPay)} 포함`, lead: true },
          { label: '주휴수당 대상', value: t ? `${t.holidayPayTargetCount}명` : '–', sub: '알바생 주 15시간 이상' },
        ]}
      />

      {staff.length > 0 && (
        <Card>
          <div className="flex items-center justify-between border-b border-line px-6 py-4">
            <h2 className="font-bold">주간 근무 현황</h2>
            <span className="text-xs text-muted">
              {md(days[0])}–{md(days[days.length - 1])}
            </span>
          </div>
          <div className="divide-y divide-line">
            {[...fullTime, ...staff.filter((s) => s.employmentType !== 'FULL_TIME')].map((p) => {
              const full = p.employmentType === 'FULL_TIME';
              const w = v.weeks.get(days[0])!.get(p.id)!;
              // 게이지 기준: 법정 주 40시간
              const contract = 40 * 60;
              const seg = (m: number) => `${Math.min(100, (m / contract) * 100)}%`;
              return (
                // 한 줄 배치는 xl 부터: lg(사이드바가 생기는 1024px)에서는 요일 칸이 40px 남짓이라 시각이 두 줄로 꺾인다
                <div key={p.id} className="grid items-center gap-4 px-6 py-4 xl:grid-cols-[240px_1fr_120px] xl:gap-6">
                  <div className="flex items-center gap-2.5">
                    <Avatar name={p.name} id={p.id} />
                    <div className="min-w-0">
                      <div className="flex items-center gap-1.5">
                        <span className="text-sm font-medium">{p.name}</span>
                        {full && <Badge tone="staff">{p.title}</Badge>}
                      </div>
                      <div className="text-xs text-muted">
                        {w.tentativeMin || w.leaveMin
                          ? [`확정 ${hours(w.workMin)}`, w.tentativeMin && `미정 ${hours(w.tentativeMin)}`, w.leaveMin && `연차 ${hours(w.leaveMin)}`].filter(Boolean).join(' · ')
                          : `확정 ${hours(w.workMin)}`}
                      </div>
                    </div>
                  </div>
                  <div className="grid grid-cols-7 gap-1.5 text-center text-xs">
                    {DAY_LABELS.map((d, i) => {
                      const here = current.shifts.filter((x) => x.staffId === p.id && x.date === week[i]);
                      const s = here[0];
                      // 알바생 칸은 파트 색(하루에 파트가 둘이면 첫 파트 색)
                      const tone = PART_TONE[store.parts.find((x) => x.id === s?.partId)?.tone ?? ''] ?? 'bg-staff-bg text-staff';
                      const leave = current.leaves.some((l) => l.staffId === p.id && l.date === week[i]);
                      return (
                        <div
                          key={d}
                          className={cx(
                            'rounded-md px-1 py-2',
                            !week[i] ? 'text-muted' : s?.tentative ? 'border-[1.5px] border-dashed border-staff text-staff' : s ? tone : leave ? 'bg-brand-subtle text-muted' : 'border border-line text-muted',
                          )}
                        >
                          <div>{d}</div>
                          <div className="font-medium tabular-nums">{!week[i] ? '–' : s ? (s.tentative ? '미정' : here.map((x) => <div key={x.id}>{shortRange(x.start, x.end).replace(/시$/, '')}</div>)) : leave ? '연차' : '휴무'}</div>
                        </div>
                      );
                    })}
                  </div>
                  <div className="xl:text-right">
                    <div className="tabular-nums">
                      <span className="text-xl font-medium">{hours(w.workMin + w.tentativeMin + w.leaveMin)}</span>
                      {full && <span className="text-xs text-muted"> / 40h</span>}
                    </div>
                    {!full && w.workMin >= 15 * 60 && <div className="text-xs text-muted">주 15시간 이상</div>}
                    <div className={cx('mt-1.5 flex h-1.5 overflow-hidden rounded-full bg-brand-subtle', !full && 'hidden')}>
                      <span className="bg-staff" style={{ width: seg(w.workMin) }} />
                      <span className="bg-staff-bg" style={{ width: seg(w.tentativeMin) }} />
                      <span className="bg-line-strong" style={{ width: seg(w.leaveMin) }} />
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        </Card>
      )}
    </div>
  );
}
