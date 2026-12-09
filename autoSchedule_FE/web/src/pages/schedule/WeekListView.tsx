// 주간 목록 보기: 좁은 화면에서 한 주를 날짜별 세로 목록으로 본다. 근무를 누르면 수정 창
import { blockKind, blockText } from '../../components/shiftDisplay';
import { Button, Card, ShiftBlock } from '../../components/ui';
import { dayLabel } from '../../lib/time';
import type { Schedule, Staff, Store } from '../../types';
import type { DialogTarget } from './ShiftDialog';
import { ShortMark } from './WeekGrid';

interface Props {
  schedule: Schedule;
  staff: Staff[];
  store: Store;
  problems: Map<string, string[]>;
  /** 그 주에서 이 달에 속한 날짜만 */
  dates: string[];
  short?: Set<string | undefined>;
  onOpen: (t: DialogTarget) => void;
}

export default function WeekListView({ schedule, staff, store, problems, dates, short, onOpen }: Props) {
  const name = (id: number) => staff.find((s) => s.id === id)?.name ?? '?';
  return (
    <div className="space-y-3">
      {dates.map((d) => {
        const shifts = schedule.shifts.filter((s) => s.date === d).sort((a, b) => a.start.localeCompare(b.start));
        const leaves = schedule.leaves.filter((l) => l.date === d);
        return (
          <Card key={d} className="p-3">
            <div className="flex items-center justify-between gap-2">
              <h3 className="text-sm font-bold">
                {dayLabel(d)}
                {short?.has(d) && <ShortMark />}
              </h3>
              <Button variant="ghost" onClick={() => onOpen({ date: d })}>
                + 근무 추가
              </Button>
            </div>
            <div className="mt-2 space-y-1.5">
              {shifts.map((s) => {
                const { title, sub } = blockText(s, store);
                return (
                  <ShiftBlock
                    key={s.id}
                    kind={blockKind(s, store)}
                    title={`${name(s.staffId)} · ${title}`}
                    sub={sub}
                    problems={problems.get(s.id)}
                    onClick={() => onOpen({ date: d, shift: s })}
                  />
                );
              })}
              {leaves.length > 0 && <p className="text-caption text-muted">연차 {leaves.map((l) => name(l.staffId)).join(', ')}</p>}
              {!shifts.length && !leaves.length && <p className="text-caption text-muted">근무 없음</p>}
            </div>
          </Card>
        );
      })}
    </div>
  );
}
