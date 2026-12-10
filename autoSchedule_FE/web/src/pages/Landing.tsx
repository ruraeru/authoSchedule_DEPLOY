// 소개 페이지: 로그인하지 않고 첫 주소로 들어온 사람이 본다
import { Link, Navigate } from 'react-router-dom';
import { Card } from '../components/ui';
import { useAuth } from '../store/auth';
import { PublicShell } from './Legal';

const POINTS: [string, string][] = [
  ['조건만 고르면 한 달 근무표', '필요 인원, 가능 시간, 휴무 요청을 맞춰 몇 초 만에 채웁니다. 휴게시간, 주 근로시간, 연소자 기준에 걸리는 배치는 만들지 않습니다.'],
  ['가능 시간은 알바생이 직접', '링크 하나를 단체방에 올리면 됩니다. 알바생은 가입 없이 이름과 PIN으로 가능한 요일과 쉬는 날을 냅니다.'],
  ['인건비를 미리 확인', '주휴수당과 가산수당까지 더한 한 달 인건비를 근무표를 고치는 대로 다시 계산합니다. 주 15시간 선도 함께 보여 줍니다.'],
  ['확정하면 바로 공유', '확정한 근무표는 알바생 링크에서 바로 보입니다. 내 근무만 모아 보거나 전체를 볼 수 있습니다.'],
];

export default function Landing() {
  const { user } = useAuth();
  if (user) return <Navigate to="/" replace />;
  return (
    <PublicShell>
      <section className="pt-10 pb-12 sm:pt-16">
        <h1 className="text-display font-bold sm:text-[40px] sm:leading-tight">
          알바 근무표,
          <br />
          조건만 고르면 끝.
        </h1>
        <p className="mt-4 max-w-xl text-muted">카페·식당·편의점 사장님을 위한 근무표 도구입니다. 가능 시간을 모으고, 한 달 표를 짜고, 인건비를 확인하는 일을 한 곳에서 합니다.</p>
        <div className="mt-7 flex flex-wrap items-center gap-3">
          {/* 링크 하나가 버튼 모양이다(ui.tsx Button 의 primary 와 같은 클래스). a 안에 button 을 넣지 않는다 */}
          <Link
            to="/signup"
            className="inline-flex h-10 items-center justify-center rounded-full bg-ink px-[18px] text-sm font-medium whitespace-nowrap text-white transition-colors hover:bg-ink/85 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ink"
          >
            무료로 시작하기
          </Link>
          <Link to="/login" className="py-0.5 text-sm underline underline-offset-2">
            이미 계정이 있어요
          </Link>
        </div>
        <p className="mt-3 text-caption text-muted">지금은 모든 기능이 무료입니다. 앱 설치가 필요 없습니다.</p>
      </section>
      {/* 좁은 화면에서는 글자가 읽히는 크기로 두고 옆으로 민다 */}
      <div className="mb-8 overflow-x-auto rounded-card border border-line">
      <img
        src="/preview.jpg"
        alt="한 주 근무표 화면. 알바생마다 요일별 오픈·미들·마감 근무가 색으로 채워져 있고, 인원이 모자란 날은 '부족'으로 표시된다."
        width={1689}
        height={884}
        className="h-96 w-auto max-w-none sm:h-auto sm:w-full"
      />
      </div>
      <section className="grid gap-4 sm:grid-cols-2">
        {POINTS.map(([title, body]) => (
          <Card key={title} className="p-6">
            <h2 className="font-bold">{title}</h2>
            <p className="mt-2 text-sm text-muted">{body}</p>
          </Card>
        ))}
      </section>
      <p className="mt-8 text-caption text-muted">인건비와 근로 기준 점검 결과는 참고용입니다. 실제 임금 지급과 법 준수는 사장님이 확인해야 합니다.</p>
    </PublicShell>
  );
}
