// DESIGN.md(Notion 분석)의 컴포넌트(button, card, badge-tag, pill-tab, text-input, stat-row, modal)와 대응하는 공통 UI
import { useEffect, type ButtonHTMLAttributes, type ReactNode } from 'react';
import Icon from './Icon';

const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(' ');
export { cx };

type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger';

export function Button({
  variant = 'secondary',
  size = 'md',
  className,
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: ButtonVariant; size?: 'sm' | 'md' }) {
  return (
    <button
      className={cx(
        'inline-flex items-center justify-center gap-1.5 rounded-control font-medium whitespace-nowrap transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand disabled:cursor-not-allowed disabled:opacity-40',
        size === 'md' ? 'h-10 px-[18px] text-sm' : 'h-8 px-3 text-xs',
        // 보라(primary)는 화면의 주요 동작 하나에만
        variant === 'primary' && 'bg-brand text-white hover:bg-brand-pressed disabled:bg-line disabled:text-muted disabled:opacity-100',
        variant === 'secondary' && 'border border-line-strong hover:bg-bg',
        variant === 'ghost' && 'text-ink hover:bg-bg',
        variant === 'danger' && 'border border-danger bg-surface text-danger hover:bg-danger-subtle',
        className,
      )}
      {...props}
    />
  );
}

export type Tone = 'neutral' | 'brand' | 'danger' | 'warning' | 'success' | 'staff' | 'open' | 'middle' | 'close';

const toneClass: Record<Tone, string> = {
  neutral: 'bg-brand-subtle text-muted',
  brand: 'bg-brand-subtle text-ink',
  open: 'bg-open-bg text-open',
  middle: 'bg-middle-bg text-middle',
  close: 'bg-close-bg text-close',
  danger: 'bg-danger-subtle text-danger',
  warning: 'bg-warning-subtle text-warning',
  success: 'bg-success-subtle text-success',
  staff: 'bg-staff-bg text-staff',
};

export function Badge({ tone = 'neutral', children, className }: { tone?: Tone; children: ReactNode; className?: string }) {
  return (
    <span className={cx('inline-flex h-[22px] items-center rounded-md px-2 text-caption font-semibold whitespace-nowrap', toneClass[tone], className)}>
      {children}
    </span>
  );
}

export function Card({ children, className }: { children: ReactNode; className?: string }) {
  return <section className={cx('rounded-card border border-line bg-surface', className)}>{children}</section>;
}

// 사람마다 고정된 색(신원 표시용, 데이터 색 아님). id 순으로 돌려 쓴다
const TINTS = ['bg-open-bg text-open', 'bg-middle-bg text-middle', 'bg-close-bg text-close', 'bg-staff-bg text-staff', 'bg-brand-subtle text-ink'];

export function Avatar({ name, id = 0, size = 'md' }: { name: string; id?: number; size?: 'md' | 'lg' }) {
  return (
    <span className={cx('grid shrink-0 place-items-center rounded-full font-medium', size === 'md' ? 'size-8 text-xs' : 'size-10 text-sm', TINTS[(Math.max(id, 1) - 1) % TINTS.length])}>
      {name[0]}
    </span>
  );
}

export function Segmented<T extends string>({
  value,
  options,
  onChange,
}: {
  value: T;
  options: { value: T; label: string }[];
  onChange: (v: T) => void;
}) {
  return (
    // pill-tab: 고른 것은 검정 알약, 나머지는 테두리만
    <div className="inline-flex max-w-full gap-1.5 overflow-x-auto">
      {options.map((o) => (
        <button
          key={o.value}
          onClick={() => onChange(o.value)}
          aria-pressed={o.value === value}
          className={cx(
            'h-8 shrink-0 rounded-full border px-4 text-sm font-medium whitespace-nowrap transition-colors',
            o.value === value ? 'border-ink bg-ink text-white' : 'border-line text-muted hover:text-ink',
          )}
        >
          {o.label}
        </button>
      ))}
    </div>
  );
}

export type BlockKind = 'open' | 'middle' | 'close' | 'staff' | 'tentative' | 'leave';

const blockClass: Record<BlockKind, string> = {
  open: 'bg-open-bg text-open',
  middle: 'bg-middle-bg text-middle',
  close: 'bg-close-bg text-close',
  staff: 'bg-staff-bg text-staff',
  tentative: 'bg-surface text-staff border-[1.5px] border-dashed border-staff',
  leave: 'bg-brand-subtle text-muted',
};

export function ShiftBlock({
  kind,
  title,
  sub,
  onClick,
  className,
  problems,
}: {
  kind: BlockKind;
  title: ReactNode;
  sub?: ReactNode;
  onClick?: () => void;
  className?: string;
  /** 규칙 위반 사유(error). 있으면 빨간 테두리와 title·스크린리더 문구를 단다 */
  problems?: string[];
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      title={problems?.join('\n')}
      className={cx('block w-full rounded-md px-2.5 py-2 text-left leading-tight hover:brightness-[0.97]', blockClass[kind], problems && 'ring-2 ring-inset ring-danger', className)}
    >
      {problems && <span className="sr-only">규칙 위반: {problems.join(', ')}. </span>}
      <span className="block truncate text-xs font-medium">{title}</span>
      {sub && <span className="mt-0.5 block truncate text-xs">{sub}</span>}
    </button>
  );
}

export function Modal({ title, onClose, children, footer }: { title: string; onClose: () => void; children: ReactNode; footer?: ReactNode }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);
  return (
    <div className="fixed inset-0 z-50 grid place-items-center bg-ink/30 p-4" onMouseDown={onClose}>
      <div
        role="dialog"
        aria-modal="true"
        aria-label={title}
        className="max-h-[90vh] w-full max-w-[440px] overflow-y-auto rounded-card bg-surface shadow-modal"
        onMouseDown={(e) => e.stopPropagation()}
      >
        <header className="flex items-center justify-between px-6 pt-5 pb-2">
          <h2 className="font-semibold">{title}</h2>
          <button onClick={onClose} className="text-muted hover:text-ink" aria-label="닫기">
            <Icon name="x" size={18} />
          </button>
        </header>
        <div className="space-y-4 px-6 py-3">{children}</div>
        {footer && <footer className="flex justify-end gap-2 px-6 pt-4 pb-5">{footer}</footer>}
      </div>
    </div>
  );
}

export function Field({ label, children, hint }: { label: string; children: ReactNode; hint?: string }) {
  return (
    <label className="block">
      <span className="mb-1.5 block text-sm font-medium">{label}</span>
      {children}
      {hint && <span className="mt-1 block text-xs text-muted">{hint}</span>}
    </label>
  );
}

/** 너비 없는 입력칸 모양. 너비를 따로 줄 때 쓴다 (inputClass의 w-full이 다른 너비를 이기므로) */
export const inputBase =
  'rounded-control border border-line-strong bg-surface px-3 text-sm outline-none focus:border-brand focus:ring-1 focus:ring-brand';
// 기본 높이 44px(text-input). 표 안의 촘촘한 칸은 inputBase에 높이를 따로 준다
export const inputClass = `${inputBase} h-11 w-full`;

/** 통계 띠: 카드 하나를 세로선으로 나눈다. 아이콘·색 없음. lead는 답이 되는 수치 하나 */
export function StatStrip({ items }: { items: { label: string; value: ReactNode; sub?: ReactNode; lead?: boolean }[] }) {
  return (
    <div className="grid divide-y divide-line rounded-card bg-bg sm:grid-cols-3 sm:divide-x sm:divide-y-0">
      {items.map((s) => (
        <div key={s.label} className="px-6 py-6">
          <div className="text-sm text-muted">{s.label}</div>
          <div className={cx('mt-1 tabular-nums', s.lead ? 'text-display font-semibold' : 'text-title font-semibold')}>{s.value}</div>
          {s.sub && <div className="mt-1 text-xs text-muted">{s.sub}</div>}
        </div>
      ))}
    </div>
  );
}

export function Loading() {
  return <div className="p-10 text-sm text-muted">불러오는 중…</div>;
}
