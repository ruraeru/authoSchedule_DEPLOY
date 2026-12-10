import { useQueryClient } from '@tanstack/react-query';
import { Navigate, NavLink, Outlet, useLocation } from 'react-router-dom';
import { auth } from '../api/auth';
import { useStore, useStores } from '../api/queries';
import { storeLabels } from '../lib/stores';
import { useAuth } from '../store/auth';
import { switchStore } from '../store/currentStore';
import Icon, { Mark, type IconName } from './Icon';
import VerifyNotice from './VerifyNotice';
import { cx } from './ui';

// short는 좁은 화면 하단 탭의 이름
const NAV: { to: string; label: string; short?: string; icon: IconName; end?: boolean }[] = [
  { to: '/', label: '대시보드', short: '홈', icon: 'dashboard', end: true },
  { to: '/schedules', label: '근무표', icon: 'calendar' },
  { to: '/staff', label: '직원·알바생 관리', short: '직원', icon: 'users' },
  { to: '/templates', label: '템플릿', icon: 'copy' },
  { to: '/settings', label: '매장 설정', short: '설정', icon: 'settings' },
];

export default function Layout() {
  const { data: store, error: storeError, refetch: refetchStore } = useStore();
  const { data: stores } = useStores();
  const { user, setUser } = useAuth();
  const qc = useQueryClient();
  const { pathname, search } = useLocation();
  const logout = async () => {
    await auth.logout();
    setUser(null);
    qc.clear();
  };
  // 로그인 안 했으면 로그인 화면으로, 끝나면 원래 가려던 곳으로 돌아온다
  if (!user) return pathname === '/' ? <Navigate to="/about" replace /> : <Navigate to="/login" replace state={{ from: pathname + search }} />;
  // 1024px 이상: 회색 사이드바 + 흰 시트 본문(위·오른쪽·아래 8px 띄움). 그 미만: 위에 매장 띠, 아래에 고정 탭
  return (
    <div className="min-h-screen lg:flex">
      <aside className="bg-bg lg:sticky lg:top-0 lg:flex lg:h-screen lg:w-60 lg:shrink-0 lg:flex-col lg:px-4 lg:pt-5 lg:pb-4">
        <div className="flex items-center gap-2.5 px-4 py-3 lg:px-2 lg:pt-1.5 lg:pb-5">
          <Mark />
          <div className="min-w-0 flex-1 leading-tight">
            <div className="text-sm font-medium">오토스케줄</div>
            <div className="truncate text-xs text-muted">{store && stores && stores.length > 1 ? (
                // 매장이 둘 이상인 계정만: 이름 자리가 전환 메뉴가 된다
                <select
                  aria-label="매장 전환"
                  className="-ml-1 max-w-full cursor-pointer truncate rounded-control bg-transparent py-0.5 pr-1 text-xs text-ink hover:bg-brand-subtle focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ink"
                  value={store.id}
                  onChange={(e) => {
                    switchStore(Number(e.target.value));
                    e.target.value = String(store.id); // 떠나기를 취소하면 예전 매장 그대로 보이게
                  }}
                >
                  {storeLabels(stores).map((label, i) => (
                    <option key={stores[i].id} value={stores[i].id}>
                      {label}
                    </option>
                  ))}
                </select>
              ) : store ? (
                [store.name, store.branch].filter(Boolean).join(' · ')
              ) : storeError ? (
                <button onClick={() => refetchStore()} className="text-danger underline underline-offset-2">매장 정보를 못 불러왔어요 · 다시 시도</button>
              ) : (
                ' '
              )}</div>
          </div>
          <button onClick={logout} className="shrink-0 rounded-full p-2 text-muted hover:bg-brand-subtle hover:text-ink lg:hidden" aria-label="로그아웃" title="로그아웃">
            <Icon name="logout" size={18} />
          </button>
        </div>
        <nav
          aria-label="주 메뉴"
          className="fixed inset-x-0 bottom-0 z-40 flex border-t border-line bg-surface pb-[env(safe-area-inset-bottom)] lg:static lg:z-auto lg:flex-col lg:gap-0.5 lg:border-0 lg:bg-transparent lg:pb-0"
        >
          {NAV.map((n) => (
            <NavLink
              key={n.to}
              to={n.to}
              end={n.end}
              className={({ isActive }) =>
                cx(
                  'flex h-14 flex-1 flex-col items-center justify-center gap-0.5 text-micro lg:h-9 lg:flex-none lg:flex-row lg:justify-start lg:gap-2.5 lg:rounded-control lg:px-2.5 lg:text-sm',
                  isActive ? 'font-medium text-ink lg:bg-brand-subtle' : 'text-muted hover:text-ink lg:hover:bg-brand-subtle/60',
                )
              }
            >
              <Icon name={n.icon} size={18} />
              <span className="lg:hidden">{n.short ?? n.label}</span>
              <span className="hidden lg:inline">{n.label}</span>
            </NavLink>
          ))}
        </nav>
        <div className="hidden items-center gap-2.5 px-2 py-2 lg:mt-auto lg:flex">
          <span className="grid size-8 shrink-0 place-items-center rounded-full bg-staff-bg text-xs font-medium text-staff">{user.name[0]}</span>
          <div className="min-w-0 flex-1 leading-tight">
            <div className="truncate text-sm font-medium">{user.name}</div>
            <div className="truncate text-xs text-muted">{user.email}</div>
          </div>
          <button onClick={logout} className="shrink-0 rounded-full p-1.5 text-muted hover:bg-brand-subtle hover:text-ink" aria-label="로그아웃" title="로그아웃">
            <Icon name="logout" size={18} />
          </button>
        </div>
      </aside>
      <div className="min-w-0 flex-1 lg:py-2 lg:pr-2">
        {/* 좁은 화면에서는 하단 탭(56px)에 본문이 가리지 않게 아래를 띄운다 */}
        <main className="min-h-screen bg-surface px-4 pt-6 pb-24 lg:min-h-[calc(100vh-16px)] lg:rounded-2xl lg:border lg:border-line lg:px-8 lg:py-7">
          <VerifyNotice />
          <Outlet />
        </main>
      </div>
    </div>
  );
}
