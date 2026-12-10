import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { createBrowserRouter, Outlet, RouterProvider, useMatches } from 'react-router-dom';
import Layout from './components/Layout';
import RouteError from './components/RouteError';
import './index.css';
import Dashboard from './pages/Dashboard';
import AuthPage from './pages/Auth';
import CreateSchedule from './pages/CreateSchedule';
import Generate from './pages/Generate';
import Landing from './pages/Landing';
import { Privacy, Terms } from './pages/Legal';
import { ForgotPassword, ResetPassword } from './pages/Reset';
import NotFound from './pages/NotFound';
import Onboarding from './pages/Onboarding';
import Portal from './pages/Portal';
import ScheduleEditor from './pages/schedule/ScheduleEditor';
import Schedules from './pages/Schedules';
import Settings from './pages/Settings';
import StaffPage from './pages/Staff';
import Templates from './pages/Templates';
import VerifyEmail from './pages/VerifyEmail';
import { useAuth } from './store/auth';

const queryClient = new QueryClient({ defaultOptions: { queries: { staleTime: 30_000, retry: 1 } } });

/** 로그아웃 상태로 없는 주소에 오면 로그인으로 보내지 않고 안내를 보여준다. 아는 주소는 Layout 의 가드가 로그인으로 보낸다 */
function Guard() {
  const user = useAuth((s) => s.user);
  const matches = useMatches();
  return !user && matches[matches.length - 1]?.handle === 'notFound' ? <NotFound /> : <Outlet />;
}

const router = createBrowserRouter([
  { errorElement: <RouteError />, children: [
    { path: '/login', element: <AuthPage mode="login" /> },
    { path: '/signup', element: <AuthPage mode="signup" /> },
    { path: '/onboarding', element: <Onboarding /> },
    { path: '/s/:code', element: <Portal /> },
    { path: '/about', element: <Landing /> },
    { path: '/terms', element: <Terms /> },
    { path: '/privacy', element: <Privacy /> },
    { path: '/forgot-password', element: <ForgotPassword /> },
    { path: '/reset-password', element: <ResetPassword /> },
    { path: '/verify-email', element: <VerifyEmail /> },
    { element: <Guard />, children: [{
      element: <Layout />,
      children: [
        { path: '/', element: <Dashboard /> },
        { path: '/schedules', element: <Schedules /> },
        { path: '/schedules/new', element: <Generate /> },
        { path: '/schedules/manual', element: <CreateSchedule /> },
        { path: '/schedules/:id', element: <ScheduleEditor /> },
        { path: '/staff', element: <StaffPage /> },
        { path: '/templates', element: <Templates /> },
        { path: '/settings', element: <Settings /> },
        { path: '*', element: <NotFound />, handle: 'notFound' },
      ],
    }] },
  ] },
]);

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  </StrictMode>,
);
