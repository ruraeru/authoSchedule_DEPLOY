// 오늘 06~24시: 파트별 줄에 사람마다 막대. 지금 시각은 진한 세로선 (Figma DS TodayStrip)
import { cx } from './ui';
import { rangeText } from '../lib/shiftTime';
import { fromMin, toMin } from '../lib/time';
import type { Shift, Staff, Store } from '../types';

const FROM = 6 * 60;
const TO = 24 * 60;
const pct = (m: number) => `${((Math.min(Math.max(m, FROM), TO) - FROM) / (TO - FROM)) * 100}%`;
const TONE: Record<string, string> = { open: 'bg-open-bg text-open', middle: 'bg-middle-bg text-middle', close: 'bg-close-bg text-close', staff: 'bg-staff-bg text-staff' };
const short = (t: string) => (t.endsWith(':00') ? String(Number(t.slice(0, 2))).padStart(2, '0') : t);

export default function TodayStrip({ shifts, staff, store, now }: { shifts: Shift[]; staff: Staff[]; store: Store; now?: number }) {
  const name = (id: number) => staff.find((s) => s.id === id)?.name ?? '?';
  const lanes = [
    ...store.parts.map((p) => ({ key: p.id, label: p.name, tone: p.tone as string, items: shifts.filter((s) => s.partId === p.id) })),
    { key: 'staff', label: '직원', tone: 'staff', items: shifts.filter((s) => !s.partId) },
  ].filter((l) => l.items.length);
  const ticks = [6, 9, 12, 15, 18, 21, 24];

  if (!lanes.length) return <p className="py-6 text-sm text-muted">이 날은 근무가 없습니다.</p>;
  return (
    <>
    {/* 좁은 화면에서는 18시간 띠가 잘려서 목록으로 보여준다 */}
    <ul className="space-y-1.5 sm:hidden">
      {lanes.flatMap((l) =>
        l.items
          .slice()
          .sort((a, b) => a.start.localeCompare(b.start))
          .map((s) => {
            const on = now !== undefined && toMin(s.start) <= now && now < toMin(s.end);
            return (
              <li key={s.id} className={cx('flex items-center gap-2 rounded-md px-2.5 py-2 text-sm', TONE[l.tone] ?? TONE.staff, s.tentative && 'border-[1.5px] border-dashed border-staff bg-surface')}>
                <span className="w-14 shrink-0 truncate text-xs">{l.label}</span>
                <span className="min-w-0 flex-1 truncate font-medium">{name(s.staffId)}</span>
                {on && <span className="text-xs font-medium">근무 중</span>}
                <span className="tabular-nums">
                  {short(s.start)}–{short(s.end)}
                </span>
              </li>
            );
          }),
      )}
    </ul>
    <div className="hidden overflow-x-auto sm:block">
      <div className="relative grid min-w-[640px] grid-cols-[72px_1fr] gap-x-3">
        <span />
        <div className="relative h-5 text-xs text-muted tabular-nums">
          {ticks.map((h) => (
            <span key={h} className={cx('absolute', h === 24 && '-translate-x-full', h > 6 && h < 24 && '-translate-x-1/2')} style={{ left: pct(h * 60) }}>
              {String(h).padStart(2, '0')}
            </span>
          ))}
        </div>
        {lanes.map((l) => (
          <div key={l.key} className="contents">
            <span className="pt-2 text-xs font-medium text-muted">{l.label}</span>
            <div className="relative mt-1.5 space-y-1">
              {ticks.map((h) => (
                <span key={h} aria-hidden className="absolute inset-y-0 w-px bg-line" style={{ left: pct(h * 60) }} />
              ))}
              {l.items
                .slice()
                .sort((a, b) => a.start.localeCompare(b.start))
                .map((s) => (
                  <div key={s.id} className="relative h-[30px]">
                    <div
                      className={cx('absolute inset-y-0 flex items-center gap-1.5 overflow-hidden rounded-md px-2.5 text-xs whitespace-nowrap', TONE[l.tone] ?? TONE.staff, s.tentative && 'border-[1.5px] border-dashed border-staff bg-surface')}
                      style={{ left: pct(toMin(s.start)), right: `calc(100% - ${pct(toMin(s.end))})` }}
                      title={`${name(s.staffId)} ${rangeText(s.start, s.end)}`}
                    >
                      <span className="font-medium">{name(s.staffId)}</span>
                      <span className="tabular-nums">
                        {short(s.start)}–{short(s.end)}
                      </span>
                    </div>
                  </div>
                ))}
            </div>
          </div>
        ))}
        {now !== undefined && now >= FROM && now <= TO && (
          // 격자 칸을 차지하면 자동 배치되는 눈금·줄이 한 칸씩 밀린다. 칸 밖에서 시간 열(72px + 간격 12px 뒤) 위에 겹친다
          <div className="pointer-events-none absolute inset-y-0 right-0 left-[84px]">
            <span className="absolute inset-y-0 w-[1.5px] bg-ink" style={{ left: pct(now) }} />
            <span className="absolute -top-0.5 -translate-x-1/2 bg-surface px-1 text-xs font-medium tabular-nums" style={{ left: pct(now) }}>
              {fromMin(now)}
            </span>
          </div>
        )}
      </div>
    </div>
    </>
  );
}
