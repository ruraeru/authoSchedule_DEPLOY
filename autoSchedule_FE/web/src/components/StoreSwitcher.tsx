import { useEffect, useId, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { storeLabels } from '../lib/stores';
import { switchStore } from '../store/currentStore';
import type { Store, StoreSummary } from '../types';
import Icon, { Mark } from './Icon';
import { cx, focusRing } from './ui';

/**
 * 매장이 둘 이상인 계정의 사이드바 머리: 로고·매장 이름·지점을 누르면 매장 목록이 펼쳐진다.
 * 펼침 버튼(disclosure) 방식이라 Tab으로 항목을 오가고 Esc·바깥 클릭으로 닫는다.
 */
export default function StoreSwitcher({ store, stores }: { store: Store; stores: StoreSummary[] }) {
  const [open, setOpen] = useState(false);
  const root = useRef<HTMLDivElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const listId = useId();
  const labels = storeLabels(stores);

  useEffect(() => {
    if (!open) return;
    root.current?.querySelector<HTMLElement>('[aria-current="true"]')?.focus();
    const onDown = (e: MouseEvent) => !root.current?.contains(e.target as Node) && setOpen(false);
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return;
      setOpen(false);
      trigger.current?.focus();
    };
    document.addEventListener('mousedown', onDown);
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('mousedown', onDown);
      document.removeEventListener('keydown', onKey);
    };
  }, [open]);

  return (
    <div ref={root} className="relative min-w-0 flex-1">
      <button
        ref={trigger}
        type="button"
        aria-label={`매장 전환, 지금 ${labels[stores.findIndex((s) => s.id === store.id)] ?? store.name}`}
        aria-expanded={open}
        aria-controls={listId}
        onClick={() => setOpen((v) => !v)}
        className={cx('flex w-full items-center gap-2.5 rounded-control p-1.5 text-left hover:bg-brand-subtle', open && 'bg-brand-subtle', focusRing)}
      >
        <Mark />
        <span className="min-w-0 flex-1 leading-tight">
          <span className="block truncate text-sm font-medium">{store.name}</span>
          <span className="block truncate text-xs text-muted">{store.branch || `매장 ${stores.length}개`}</span>
        </span>
        <Icon name="chevrons-up-down" size={16} className="shrink-0 text-muted" />
      </button>
      {open && (
        <div id={listId} className="absolute inset-x-0 top-full z-50 mt-1 min-w-56 rounded-xl border border-line bg-surface p-1 shadow-modal">
          <ul>
            {stores.map((s, i) => {
              const current = s.id === store.id;
              const dup = labels[i].match(/ \(\d+\)$/)?.[0] ?? ''; // 이름·지점이 같은 매장 구분
              return (
                <li key={s.id}>
                  <button
                    type="button"
                    aria-current={current}
                    onClick={() => (current ? setOpen(false) : switchStore(s.id))}
                    className={cx('flex w-full items-center gap-2 rounded-control px-2.5 py-2 text-left hover:bg-brand-subtle', focusRing)}
                  >
                    <span className="min-w-0 flex-1 leading-tight">
                      <span className={cx('block truncate text-sm', current && 'font-medium')}>{s.name + dup}</span>
                      {s.branch && <span className="block truncate text-xs text-muted">{s.branch}</span>}
                    </span>
                    {current && <Icon name="check" size={16} className="shrink-0" />}
                  </button>
                </li>
              );
            })}
          </ul>
          <div className="mt-1 border-t border-line pt-1">
            <Link
              to="/settings"
              onClick={() => setOpen(false)}
              className={cx('flex items-center gap-2 rounded-control px-2.5 py-2 text-sm text-muted hover:bg-brand-subtle hover:text-ink', focusRing)}
            >
              <Icon name="settings" size={16} />
              매장 추가·관리
            </Link>
          </div>
        </div>
      )}
    </div>
  );
}
