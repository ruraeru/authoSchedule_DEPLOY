import { Button } from './ui';

/** 화면 그리는 중 예상 못 한 오류가 나면 빈 화면 대신 보여준다 (react-router errorElement) */
export default function RouteError() {
  return (
    <div role="alert" className="mx-auto flex max-w-md flex-col items-start gap-3 p-10">
      <h1 className="text-title font-bold">문제가 생겼습니다</h1>
      <p className="text-sm text-muted">화면을 표시하는 중 오류가 발생했습니다. 새로고침해도 계속되면 잠시 후 다시 시도해 주세요. 저장하지 않은 변경 사항은 사라질 수 있습니다.</p>
      <Button variant="primary" onClick={() => window.location.reload()}>
        새로고침
      </Button>
    </div>
  );
}
