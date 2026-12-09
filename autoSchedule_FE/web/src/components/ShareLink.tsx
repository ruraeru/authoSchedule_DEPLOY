import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { api } from '../api';
import { keys } from '../api/queries';
import Icon from './Icon';
import { Button, Card, cx, inputBase } from './ui';

/** 알바생 링크: 가입 없이 가능 시간을 내고 확정된 근무표를 본다. 카카오톡 등에 붙여 보낸다 */
export default function ShareLink({ code, title = '알바생 링크', className }: { code?: string | null; title?: string; className?: string }) {
  const qc = useQueryClient();
  const [copied, setCopied] = useState(false);
  const rotate = useMutation({ mutationFn: api.rotateShareCode, onSuccess: () => qc.invalidateQueries({ queryKey: keys.store }) });
  if (!code) return null;
  const url = `${location.origin}/s/${code}`;
  // http 등 클립보드를 못 쓰는 환경에서는 입력칸을 눌러 직접 복사한다
  const copy = () => navigator.clipboard?.writeText(url).then(() => setCopied(true), () => setCopied(false));

  return (
    <Card className={cx('space-y-2 p-4', className)}>
      <div className="flex flex-wrap items-baseline justify-between gap-x-3">
        <span className="text-sm font-medium">{title}</span>
        <span className="text-micro text-muted">가입 없이 이름과 PIN으로 가능 시간을 내고, 확정된 근무표를 봅니다</span>
      </div>
      <div className="flex flex-wrap items-center gap-2">
        <input readOnly aria-label="알바생 링크" className={cx(inputBase, 'min-w-0 flex-1 text-muted')} value={url} onFocus={(e) => e.target.select()} />
        <Button onClick={copy}>
          <Icon name={copied ? 'check' : 'copy'} />
          {copied ? '복사됨' : '복사'}
        </Button>
        <Button
          variant="ghost"
          disabled={rotate.isPending}
          onClick={() => window.confirm('링크를 새로 만들까요? 지금 링크는 더 이상 열리지 않고, 알바생은 새 링크로 다시 들어와야 합니다.') && (setCopied(false), rotate.mutate())}
        >
          새 링크
        </Button>
      </div>
      {rotate.error && <p className="text-sm text-danger">{rotate.error.message}</p>}
    </Card>
  );
}
