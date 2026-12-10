import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { api } from '../../api';
import { useAttendance } from '../../api/queries';
import { Badge, Button, cx, inputBase, Modal } from '../../components/ui';
import { ATTENDANCE_TOTAL_COLUMNS, attendanceCsv, attendanceFileName, attendanceTotalCells, attendanceWarn, workedLabel } from '../../lib/attendance';
import { downloadCsv } from '../../lib/csv';
import { rangeText } from '../../lib/shiftTime';
import { dayLabel } from '../../lib/time';
import type { AttendanceRow } from '../../types';

const timeInput = cx(inputBase, 'h-8 w-32 px-2 text-caption tabular-nums');

/** 한 줄. 시각을 고치면 그 줄만 저장한다. 다시 불러오면 key 가 바뀌어 입력값이 서버 값으로 돌아간다 */
function Line({ row, busy, onSave, onClear }: { row: AttendanceRow; busy: boolean; onSave: (clockIn: string, clockOut: string) => void; onClear: () => void }) {
  const [clockIn, setClockIn] = useState(row.clockIn ?? '');
  const [clockOut, setClockOut] = useState(row.clockOut ?? '');
  const changed = clockIn !== (row.clockIn ?? '') || clockOut !== (row.clockOut ?? '');
  const who = `${row.staffName} ${dayLabel(row.date)}`;
  // 하루에 근무가 둘이면 이름·날짜가 같으므로 계획 시각으로 구분한다
  const shift = `${who} ${rangeText(row.start, row.end)} 근무`;
  return (
    <tr>
      <td className="px-3 py-2 tabular-nums">{dayLabel(row.date)}</td>
      <td className="px-3 py-2 font-medium">{row.staffName}</td>
      <td className="px-3 py-2 tabular-nums text-muted">
        {rangeText(row.start, row.end)}
      </td>
      <td className="px-3 py-1.5">
        <input type="time" aria-label={`${shift} 출근 시각`} className={timeInput} value={clockIn} onChange={(e) => setClockIn(e.target.value)} />
      </td>
      <td className="px-3 py-1.5">
        <input type="time" aria-label={`${shift} 퇴근 시각`} className={timeInput} value={clockOut} onChange={(e) => setClockOut(e.target.value)} />
      </td>
      <td className="px-3 py-2 text-right tabular-nums">{workedLabel(row.workedMinutes)}</td>
      <td className="px-3 py-2">
        {attendanceWarn(row) ? <Badge tone="danger">{row.statusText}</Badge> : <span className="text-muted">{row.statusText}</span>}
        {row.edited && <span className="ml-1.5 text-micro text-muted">수정됨</span>}
      </td>
      <td className="px-3 py-1.5 text-right">
        <Button size="sm" disabled={busy || !changed || !clockIn} onClick={() => onSave(clockIn, clockOut)}>
          저장
        </Button>
        {row.id !== null && (
          <Button size="sm" variant="ghost" className="ml-1" disabled={busy} onClick={() => window.confirm(`${shift} 출퇴근 기록을 지울까요?`) && onClear()}>
            지우기
          </Button>
        )}
      </td>
    </tr>
  );
}

/** 한 달 출퇴근 기록. 상태·지각·실근무는 서버가 계산한 값이고, 여기서는 보여주고 시각을 고치고 CSV로 옮긴다 */
export default function AttendanceDialog({ scheduleId, storeName, onClose }: { scheduleId: number; storeName: string; onClose: () => void }) {
  const qc = useQueryClient();
  const { data, error, isPending } = useAttendance(scheduleId);
  const reload = () => qc.invalidateQueries({ queryKey: ['attendance'] });
  const save = useMutation({ mutationFn: api.saveAttendance, onSettled: reload });
  const clear = useMutation({ mutationFn: api.deleteAttendance, onSettled: reload });
  const busy = save.isPending || clear.isPending;
  const failed = error ?? save.error ?? clear.error;
  const th = 'px-3 py-2 font-normal';
  return (
    <Modal
      wide
      title={`출퇴근 기록${data ? ` · ${data.month}` : ''}`}
      onClose={onClose}
      footer={
        <>
          <Button onClick={onClose}>닫기</Button>
          <Button variant="primary" disabled={!data?.rows.length} onClick={() => data && downloadCsv(attendanceFileName(data.month, storeName), attendanceCsv(data))}>
            CSV 내려받기
          </Button>
        </>
      }
    >
      <div className="space-y-1 text-caption text-muted">
        <p>급여 계산은 근무표 기준입니다. 출퇴근 기록은 참고용입니다.</p>
        <p>알바생이 링크에서 누른 시각이고, 틀린 시각은 여기서 고칩니다. 지각은 5분 넘게 늦은 출근입니다.</p>
      </div>
      {failed && (
        <p role="alert" className="text-sm text-danger">
          {failed.message}
        </p>
      )}
      {isPending ? (
        <p className="text-sm text-muted">불러오는 중…</p>
      ) : !data?.rows.length ? (
        !error && <p className="text-sm text-muted">오늘까지 잡힌 근무가 없습니다.</p>
      ) : (
        <>
          {/* 좁은 화면에서는 표만 이 안에서 가로로 민다 */}
          <div className="overflow-x-auto rounded-control border border-line">
            <table className="w-full text-caption whitespace-nowrap">
              <thead className="border-b border-line text-left text-xs text-muted">
                <tr>
                  <th className={th}>날짜</th>
                  <th className={th}>이름</th>
                  <th className={th}>계획</th>
                  <th className={th}>출근</th>
                  <th className={th}>퇴근</th>
                  <th className={cx(th, 'text-right')}>실근무</th>
                  <th className={th}>상태</th>
                  <th className={th}>
                    <span className="sr-only">저장·지우기</span>
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-line">
                {data.rows.map((r) => (
                  <Line
                    key={`${r.staffId}|${r.date}|${r.start}|${r.clockIn}|${r.clockOut}`}
                    row={r}
                    busy={busy}
                    // 한쪽을 시작하면 다른 쪽의 예전 오류는 지운다(성공한 뒤에도 남아 보이지 않게)
                    onSave={(clockIn, clockOut) => {
                      clear.reset();
                      save.mutate({ staffId: r.staffId, date: r.date, start: r.start, clockIn, clockOut });
                    }}
                    onClear={() => {
                      if (r.id === null) return;
                      save.reset();
                      clear.mutate(r.id);
                    }}
                  />
                ))}
              </tbody>
            </table>
          </div>
          <div className="overflow-x-auto rounded-control border border-line">
            <table className="w-full text-caption whitespace-nowrap">
              <thead className="border-b border-line text-left text-xs text-muted">
                <tr>
                  {ATTENDANCE_TOTAL_COLUMNS.map((c, i) => (
                    <th key={c} className={cx(th, i > 0 && 'text-right')}>{c}</th>
                  ))}
                </tr>
              </thead>
              <tbody className="divide-y divide-line">
                {data.totals.map((t) => (
                  <tr key={t.staffId}>
                    {attendanceTotalCells(t).map((c, i) => (
                      <td key={i} className={cx('px-3 py-2', i > 0 && 'text-right tabular-nums')}>{c}</td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </Modal>
  );
}
