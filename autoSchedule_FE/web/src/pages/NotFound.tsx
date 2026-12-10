import { Link } from 'react-router-dom';
import { useAuth } from '../store/auth';
import { PublicShell } from './Legal';

/** 로그인했으면 Layout 본문 안에, 아니면(main.tsx Guard) 공개 페이지 틀 안에 뜬다 */
export default function NotFound() {
  const user = useAuth((s) => s.user);
  const body = (
    <div className="py-20 text-center">
      <p className="text-lg font-bold">페이지를 찾을 수 없습니다</p>
      <Link to={user ? '/' : '/about'} className="mt-3 inline-block py-0.5 text-sm underline underline-offset-2">
        {user ? '대시보드로 이동' : '오토스케줄 소개로 이동'}
      </Link>
    </div>
  );
  return user ? body : <PublicShell>{body}</PublicShell>;
}
