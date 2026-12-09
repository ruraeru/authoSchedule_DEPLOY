import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { defaultStore } from '../api/defaults';
import { keys } from '../api/queries';
import Icon from './Icon';
import { Button, Card, cx, inputBase } from './ui';

/** 알바생 링크: 가입 없이 가능 시간을 내고 확정된 근무표를 본다. 카카오톡 등에 붙여 보낸다 */
export default function ShareLink({ code, storeName, title = '알바생 링크', className }: { code?: string | null; storeName: string; title?: string; className?: string }) {
  const qc = useQueryClient();
  const [copied, setCopied] = useState<'url' | 'note' | null>(null);
  const rotate = useMutation({ mutationFn: api.rotateShareCode, onSuccess: () => qc.invalidateQueries({ queryKey: keys.store }) });
  if (!code) return null;
  const url = `${location.origin}/s/${code}`;
  // http 등 클립보드를 못 쓰는 환경에서는 입력칸을 눌러 직접 복사한다
  const note = `[${storeName}] 근무 가능 시간을 알려 주세요.\n아래 링크에서 본인 이름을 누르고 PIN 4자리를 정한 뒤, 가능한 요일과 쉬는 날을 내면 됩니다. 확정된 근무표도 여기서 볼 수 있습니다.\n${url}`;
  const copy = (what: 'url' | 'note') => navigator.clipboard?.writeText(what === 'url' ? url : note).then(() => setCopied(what), () => setCopied(null));

  return (
    <Card className={cx('space-y-2 p-4', className)}>
      <div className="flex flex-wrap items-baseline justify-between gap-x-3">
        <span className="text-sm font-medium">{title}</span>
        <span className="text-micro text-muted">가입 없이 이름과 PIN으로 가능 시간을 내고, 확정된 근무표를 봅니다</span>
      </div>
      <div className="flex flex-wrap items-center gap-2">
        <input readOnly aria-label="알바생 링크" className={cx(inputBase, 'min-w-0 flex-1 basis-full text-muted sm:basis-0')} value={url} onFocus={(e) => e.target.select()} />
        <Button onClick={() => copy('url')}>
          <Icon name={copied === 'url' ? 'check' : 'copy'} />
          {copied === 'url' ? '복사됨' : '복사'}
        </Button>
        <Button onClick={() => copy('note')} title={note}>
          {copied === 'note' ? '복사됨' : '안내 문구 복사'}
        </Button>
        <Button
          variant="ghost"
          disabled={rotate.isPending}
          onClick={() => window.confirm('링크를 새로 만들까요? 지금 링크는 더 이상 열리지 않고, 알바생은 새 링크로 다시 들어와야 합니다.') && (setCopied(null), rotate.mutate())}
        >
          새 링크
        </Button>
      </div>
      <p className="text-micro text-muted">링크를 가진 사람은 구성원 이름을 볼 수 있습니다. 단체방 밖으로 퍼졌다면 '새 링크'로 바꾸세요.</p>
      {storeName === defaultStore.name && (
        <p className="text-caption text-muted">
          알바생에게 매장 이름이 "{storeName}"으로 보입니다.{' '}
          <Link to="/settings" className="underline underline-offset-2">
            매장 이름 바꾸기
          </Link>
        </p>
      )}
      {rotate.error && <p className="text-sm text-danger">{rotate.error.message}</p>}
    </Card>
  );
}
