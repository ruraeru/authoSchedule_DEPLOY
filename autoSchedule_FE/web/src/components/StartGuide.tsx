import { Link } from 'react-router-dom';
import type { Schedule, Staff } from '../types';
import Icon from './Icon';
import { Button, Card, cx } from './ui';

/** 대시보드 첫 사용 안내. 네 단계가 모두 끝나면 아무것도 그리지 않는다. staff는 퇴사자를 포함해도 된다 */
export default function StartGuide({ staff, schedules }: { staff: Staff[]; schedules: Schedule[] }) {
  const active = staff.filter((s) => !s.retiredAt);
  const steps = [
    { label: '구성원 추가', hint: '직원과 알바생을 등록합니다.', to: '/staff', done: active.length > 0 },
    {
      label: '알바생 링크 공유',
      hint: '구성원 화면에서 링크를 복사해 단체방에 올립니다. 알바생이 가능 시간을 직접 냅니다.',
      to: '/staff',
      // 알바생이 없는 매장은 공유할 사람이 없으니 끝난 것으로 본다(구성원이 있을 때만)
      done: active.length > 0 && (active.every((s) => s.employmentType !== 'PART_TIME') || active.some((s) => s.employmentType === 'PART_TIME' && (s.hasPin || !!s.availabilitySubmittedAt))),
    },
    { label: '근무표 만들기', hint: '달만 고르면 한 달 근무표를 만듭니다.', to: '/schedules/new', done: schedules.length > 0 },
    {
      label: '근무표 확정',
      hint: '확정하면 알바생 링크에서 근무표가 보입니다.',
      to: schedules[0] ? `/schedules/${schedules[0].id}` : '/schedules',
      done: schedules.some((s) => s.status === 'CONFIRMED'),
    },
  ];
  const next = steps.findIndex((s) => !s.done);
  if (next < 0) return null;

  return (
    <Card>
      <div className="flex items-center justify-between border-b border-line px-6 py-4">
        <h2 className="font-bold">시작하기</h2>
        <span className="text-xs text-muted">
          {steps.filter((s) => s.done).length} / {steps.length} 완료
        </span>
      </div>
      <ol className="divide-y divide-line">
        {steps.map((s, i) => (
          <li key={s.label} className="flex items-center gap-3 px-6 py-3">
            <span className="flex w-5 shrink-0 justify-center text-sm text-muted tabular-nums">
              {s.done ? <Icon name="check" className="text-success" /> : i + 1}
            </span>
            <div className="min-w-0 flex-1">
              <div className={cx('text-sm', s.done ? 'text-muted' : 'font-medium')}>
                {s.label}
                {s.done && <span className="sr-only"> 완료</span>}
              </div>
              {i === next && <p className="text-xs text-muted">{s.hint}</p>}
            </div>
            {i === next ? (
              <Link to={s.to}>
                <Button size="sm">하러 가기</Button>
              </Link>
            ) : (
              !s.done && (
                <Link to={s.to} className="text-xs text-muted hover:underline">
                  바로가기
                </Link>
              )
            )}
          </li>
        ))}
      </ol>
    </Card>
  );
}
