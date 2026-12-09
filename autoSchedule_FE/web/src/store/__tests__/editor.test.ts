import { beforeEach, describe, expect, it } from 'vitest';
import type { Schedule, Shift } from '../../types';
import { useEditor } from '../editor';

const shift = (id: string, start = '09:00'): Shift => ({ id, staffId: 1, date: '2027-01-04', start, end: '17:00', partId: null, breakStart: null, breakMinutes: 0, tentative: false });
const sched = (shifts: Shift[], version = 1): Schedule => ({
  id: 1, periodStart: '2027-01-01', periodEnd: '2027-01-31', status: 'DRAFT', source: 'MANUAL',
  policy: { weeklyHolidayPay: 'ALLOW', priority: 'FAIRNESS' }, shifts, leaves: [], aiComment: '', updatedAt: 't', version,
});
const s = () => useEditor.getState();

beforeEach(() => s().load(sched([shift('a')])));

describe('저장 경쟁', () => {
  it('보낸 내용과 같으면 깨끗해지고 서버 응답을 받는다', () => {
    const sent = { shifts: s().draft!.shifts, leaves: s().draft!.leaves };
    s().markSaved(sent, sched([shift('a')], 2));
    expect(s().dirty).toBe(false);
    expect(s().draft!.version).toBe(2);
  });
  it('보내는 사이 고쳤으면 새 초안을 지키고 저장 안 됨으로 둔다', () => {
    s().edit((d) => d.shifts.push(shift('b')));
    const sent = { shifts: s().draft!.shifts, leaves: s().draft!.leaves };
    s().edit((d) => d.shifts.push(shift('c')));
    s().markSaved(sent, sched([shift('a'), shift('b')], 2));
    expect(s().dirty).toBe(true);
    expect(s().draft!.shifts.map((x) => x.id)).toEqual(['a', 'b', 'c']);
    expect(s().draft!.version).toBe(2);
  });
});

describe('실행 취소', () => {
  it('저장 뒤에도 이력이 남고, 취소해도 서버 버전은 유지된다', () => {
    s().edit((d) => d.shifts.push(shift('b')));
    const sent = { shifts: s().draft!.shifts, leaves: s().draft!.leaves };
    s().markSaved(sent, sched([shift('a'), shift('b')], 2));
    s().sync(sched([shift('a'), shift('b')], 2)); // 응답이 캐시로 들어와 다시 불러올 때
    expect(s().past).toHaveLength(1);
    s().undo();
    expect(s().draft!.shifts).toHaveLength(1);
    expect(s().draft!.version).toBe(2);
    expect(s().dirty).toBe(true);
  });
  it('서버 내용이 실제로 달라졌고 편집 중이 아니면 다시 불러온다', () => {
    s().sync(sched([shift('a', '10:00')], 3));
    expect(s().draft!.shifts[0].start).toBe('10:00');
    expect(s().past).toHaveLength(0);
  });
  it('편집 중이면 서버 값으로 덮지 않는다', () => {
    s().edit((d) => d.shifts.push(shift('b')));
    s().sync(sched([shift('a', '10:00')], 3));
    expect(s().draft!.shifts).toHaveLength(2);
  });
});
