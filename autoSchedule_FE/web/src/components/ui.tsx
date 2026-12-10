// Figma Design System 컴포넌트(Button, Badge, Avatar, SegmentItem, ShiftBlock, StatStrip, Modal)와 대응하는 공통 UI
import { useEffect, useRef, type ButtonHTMLAttributes, type ReactNode } from 'react';
import Icon from './Icon';

const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(' ');
export { cx };

/** 키보드 포커스 표시: 2px 검정 테두리(흰 바탕·회색 바탕 모두 3:1 이상). 버튼처럼 누르는 것에 붙인다 */
export const focusRing = 'focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ink';

type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger';

/** 버튼 모양. 다른 화면으로 가는 버튼은 a 안에 button 을 넣지 않고 <Link className={buttonClass()}> 로 쓴다(Tab 이 한 번만 멈춘다) */
export const buttonClass = (variant: ButtonVariant = 'secondary', size: 'sm' | 'md' = 'md', className?: string) =>
  cx(
    'inline-flex items-center justify-center gap-1.5 rounded-full font-medium whitespace-nowrap transition-colors', focusRing, 'disabled:cursor-not-allowed disabled:opacity-40',
    size === 'md' ? 'h-10 px-[18px] text-sm' : 'h-8 px-3 text-xs',
    // 검정(primary)은 화면당 하나
    variant === 'primary' && 'bg-ink text-white hover:bg-ink/85',
    variant === 'secondary' && 'border border-line-strong bg-surface hover:bg-bg',
    variant === 'ghost' && 'text-ink hover:bg-bg',
    variant === 'danger' && 'border border-danger bg-surface text-danger hover:bg-danger-subtle',
    className,
  );

export function Button({
  variant,
  size,
  className,
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: ButtonVariant; size?: 'sm' | 'md' }) {
  return <button className={buttonClass(variant, size, className)} {...props} />;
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
    <span className={cx('inline-flex h-[22px] items-center rounded-md px-2 text-xs font-medium whitespace-nowrap', toneClass[tone], className)}>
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
    <div className="inline-flex max-w-full gap-0.5 overflow-x-auto rounded-full bg-brand-subtle p-1">
      {options.map((o) => (
        <button
          key={o.value}
          type="button"
          aria-pressed={o.value === value}
          onClick={() => onChange(o.value)}
          className={cx(
            'h-8 shrink-0 rounded-full px-3.5 text-caption whitespace-nowrap transition-colors',
            focusRing,
            o.value === value ? 'border border-line bg-surface font-medium' : 'text-muted hover:text-ink',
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
      className={cx('block w-full rounded-md px-2.5 py-2 text-left leading-tight hover:brightness-[0.97] focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-ink', blockClass[kind], problems && 'ring-2 ring-inset ring-danger', className)}
    >
      {problems && <span className="sr-only">규칙 위반: {problems.join(', ')}. </span>}
      <span className="block truncate text-xs font-medium">
        {problems && <span aria-hidden className="mr-1 font-bold text-danger">⚠ 위반</span>}
        {title}
      </span>
      {sub && <span className="mt-0.5 block truncate text-xs">{sub}</span>}
    </button>
  );
}

const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]):not([type="hidden"]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

export function Modal({ title, onClose, children, footer, wide }: { title: string; onClose: () => void; children: ReactNode; footer?: ReactNode; wide?: boolean }) {
  const dialog = useRef<HTMLDivElement>(null);
  const downOnBackdrop = useRef(false);
  // 열릴 때 창 안으로 포커스를 옮기고, 닫힐 때 원래 있던 곳으로 돌려준다
  useEffect(() => {
    const prev = document.activeElement as HTMLElement | null;
    dialog.current?.focus();
    return () => prev?.focus?.();
  }, []);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);
  // 포커스를 창 안에 가둔다: Tab은 끝에서 처음으로 돌고, 밖으로 나간 포커스는 다시 데려온다
  useEffect(() => {
    // 창이 겹쳐 있으면 맨 위(문서에서 마지막) 창만 가둔다
    const top = () => {
      const all = document.querySelectorAll('[aria-modal="true"]');
      return !!dialog.current && all[all.length - 1] === dialog.current;
    };
    const onKey = (e: KeyboardEvent) => {
      const el = dialog.current;
      if (e.key !== 'Tab' || !el || !top()) return;
      const items = [...el.querySelectorAll<HTMLElement>(FOCUSABLE)].filter((x) => x.getClientRects().length);
      const [first, last] = [items[0], items[items.length - 1]];
      const at = document.activeElement;
      const outside = !el.contains(at) || at === el;
      // 누를 것이 없는 창은 창 자체에 머문다
      const to = !first ? el : e.shiftKey ? (outside || at === first ? last : null) : outside || at === last ? first : null;
      if (!to) return;
      e.preventDefault();
      to.focus();
    };
    const onFocus = (e: FocusEvent) => {
      const el = dialog.current;
      if (el && top() && e.target instanceof Node && !el.contains(e.target)) el.focus();
    };
    document.addEventListener('keydown', onKey);
    document.addEventListener('focusin', onFocus);
    return () => {
      document.removeEventListener('keydown', onKey);
      document.removeEventListener('focusin', onFocus);
    };
  }, []);
  return (
    // 배경에서 누르고 배경에서 뗄 때만 닫는다 (입력 중 스치는 탭으로 내용이 날아가지 않게)
    <div
      className="fixed inset-0 z-50 grid place-items-center bg-ink/30 p-4"
      onMouseDown={(e) => (downOnBackdrop.current = e.target === e.currentTarget)}
      onClick={(e) => {
        if (downOnBackdrop.current && e.target === e.currentTarget) onClose();
        downOnBackdrop.current = false;
      }}
    >
      <div
        ref={dialog}
        tabIndex={-1}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        className={cx('max-h-[90vh] w-full overflow-y-auto rounded-card bg-surface shadow-modal outline-none', wide ? 'max-w-[920px]' : 'max-w-[440px]')}
      >
        <header className="flex items-center justify-between px-6 pt-5 pb-2">
          <h2 className="font-bold">{title}</h2>
          <button onClick={onClose} className={cx('rounded-md text-muted hover:text-ink', focusRing)} aria-label="닫기">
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
      <span className="mb-1.5 block text-xs font-medium">{label}</span>
      {children}
      {hint && <span className="mt-1 block text-xs text-muted">{hint}</span>}
    </label>
  );
}

/** 너비 없는 입력칸 모양. 너비를 따로 줄 때 쓴다 (inputClass의 w-full이 다른 너비를 이기므로) */
export const inputBase =
  'h-10 rounded-control border border-line-strong bg-surface px-3 text-sm focus:border-ink focus-visible:outline-2 focus-visible:outline-ink';
export const inputClass = `${inputBase} w-full`;

/** 통계 띠: 카드 하나를 세로선으로 나눈다. 아이콘·색 없음. lead는 답이 되는 수치 하나 */
export function StatStrip({ items }: { items: { label: string; value: ReactNode; sub?: ReactNode; lead?: boolean }[] }) {
  return (
    <Card className="grid divide-y divide-line sm:grid-cols-3 sm:divide-x sm:divide-y-0">
      {items.map((s) => (
        <div key={s.label} className="px-6 py-5">
          <div className="text-sm text-muted">{s.label}</div>
          <div className={cx('mt-1 tabular-nums', s.lead ? 'text-display font-bold' : 'text-xl leading-7 font-medium')}>{s.value}</div>
          {s.sub && <div className="mt-1 text-xs text-muted">{s.sub}</div>}
        </div>
      ))}
    </Card>
  );
}

export function Loading() {
  return <div className="p-10 text-sm text-muted">불러오는 중…</div>;
}

/** 오류 문구와 다시 시도 버튼. 데이터를 못 불러왔을 때 "불러오는 중…" 대신 보여준다 */
export function ErrorState({ message, onRetry, busy }: { message: string; onRetry?: () => void; busy?: boolean }) {
  return (
    <div role="alert" className="flex flex-col items-start gap-3 p-10 text-sm">
      <p className="text-danger">{message}</p>
      {onRetry && (
        <Button onClick={onRetry} disabled={busy}>
          {busy ? '불러오는 중…' : '다시 시도'}
        </Button>
      )}
    </div>
  );
}

type QueryLike = { error: Error | null; isFetching: boolean; refetch: () => unknown };

/** 첫 로딩 자리에 둔다: 실패한 조회가 있으면 오류와 다시 시도, 아니면 불러오는 중 */
export function QueryState({ queries }: { queries: QueryLike[] }) {
  const failed = queries.filter((q) => q.error);
  if (!failed.length) return <Loading />;
  return <ErrorState message={failed[0].error!.message} busy={failed.some((q) => q.isFetching)} onRetry={() => failed.forEach((q) => q.refetch())} />;
}
