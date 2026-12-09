import { Button, cx, Modal } from '../../components/ui';
import { PAYROLL_COLUMNS, payrollCells, payrollCsv, payrollFileName, payrollRows, payrollTotals } from '../../lib/payroll';
import type { ScheduleReport } from '../../types';

const show = (v: string | number) => (typeof v === 'number' ? v.toLocaleString('ko-KR') : v);

/** 사람별 급여 표. 숫자는 전부 서버 report 값이고 여기서는 보여주고 CSV로 옮기기만 한다 */
export default function PayrollDialog({ report, storeName, dirty, onClose }: { report: ScheduleReport; storeName: string; dirty: boolean; onClose: () => void }) {
  const rows = payrollRows(report);
  const download = () => {
    const url = URL.createObjectURL(new Blob([payrollCsv(report)], { type: 'text/csv;charset=utf-8' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = payrollFileName(report.month, storeName);
    a.click();
    // 바로 지우면 사파리가 내려받기를 취소하는 일이 있다
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  };
  const line = (cells: (string | number)[], key: string | number, total?: boolean) => (
    <tr key={key} className={cx(total && 'font-bold')}>
      {cells.map((c, i) => (
        <td key={i} className={cx('px-3 py-2', i > 1 && 'text-right tabular-nums')}>{show(c)}</td>
      ))}
    </tr>
  );
  return (
    <Modal
      wide
      title={`급여 내보내기 · ${report.month}`}
      onClose={onClose}
      footer={
        <>
          <Button onClick={onClose}>닫기</Button>
          <Button variant="primary" onClick={download} disabled={!rows.length}>
            CSV 내려받기
          </Button>
        </>
      }
    >
      <div className="space-y-1 text-caption text-muted">
        <p>근무표 기준 예상 금액입니다(세전, 4대보험·세금 공제 전). 실제 출퇴근과 다를 수 있습니다.</p>
        {report.status !== 'CONFIRMED' && <p className="text-warning">아직 확정하지 않은 근무표입니다.</p>}
        {dirty && <p className="text-warning">마지막으로 저장한 근무표 기준입니다. 저장하면 다시 계산됩니다.</p>}
        {report.warnings.map((w) => (
          <p key={w}>{w}</p>
        ))}
      </div>
      {rows.length ? (
        // 좁은 화면에서는 표만 이 안에서 가로로 민다
        <div className="overflow-x-auto rounded-control border border-line">
          <table className="w-full text-caption whitespace-nowrap">
            <thead className="border-b border-line text-left text-xs text-muted">
              <tr>
                {PAYROLL_COLUMNS.map((c, i) => (
                  <th key={c} className={cx('px-3 py-2 font-normal', i > 1 && 'text-right')}>{c}</th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {rows.map((w) => line(payrollCells(w), w.workerId))}
              {line(payrollTotals(report), 'total', true)}
            </tbody>
          </table>
        </div>
      ) : (
        <p className="text-sm text-muted">이 근무표에 근무가 없습니다.</p>
      )}
    </Modal>
  );
}
