// 근무표 에디터 상태: 편집 중인 근무표와 실행 취소 이력
import { create } from 'zustand';
import type { Leave, Schedule, Shift } from '../types';

const HISTORY_LIMIT = 50;

const content = (s: { shifts: Shift[]; leaves: Leave[] }) => JSON.stringify([s.shifts, s.leaves]);
/** 서버가 정하는 값(상태·버전·수정 시각)은 실행 취소·다시 실행으로 되돌리지 않는다 */
const withMeta = (s: Schedule, from: Schedule): Schedule => ({ ...s, status: from.status, version: from.version, updatedAt: from.updatedAt });

interface EditorState {
  draft: Schedule | null;
  past: Schedule[];
  future: Schedule[];
  dirty: boolean;
  load: (s: Schedule) => void;
  /** 서버 근무표가 새로 왔을 때. 같은 근무표고 내용이 같으면 실행 취소 이력을 지우지 않는다 */
  sync: (s: Schedule) => void;
  /** 복사본을 받아 수정한다. 한 번 호출 = 실행 취소 한 단계 */
  edit: (fn: (s: Schedule) => void) => void;
  undo: () => void;
  redo: () => void;
  /** 저장 응답. 보내는 사이 고친 게 있으면 그 초안을 그대로 두고(저장 안 됨) 버전만 받는다 */
  markSaved: (sent: Pick<Schedule, 'shifts' | 'leaves'>, server: Schedule) => void;
}

export const useEditor = create<EditorState>((set, get) => ({
  draft: null,
  past: [],
  future: [],
  dirty: false,
  load: (s) => set({ draft: s, past: [], future: [], dirty: false }),
  sync: (s) => {
    const { draft, dirty } = get();
    if (draft?.id !== s.id) return get().load(s);
    if (dirty) return;
    if (content(draft) === content(s)) set({ draft: withMeta({ ...draft, aiComment: s.aiComment, policy: s.policy, engine: s.engine, totals: s.totals }, s) });
    else get().load(s);
  },
  edit: (fn) => {
    const { draft, past } = get();
    if (!draft) return;
    const next = structuredClone(draft);
    fn(next);
    set({ draft: next, past: [...past, draft].slice(-HISTORY_LIMIT), future: [], dirty: true });
  },
  undo: () => {
    const { draft, past, future } = get();
    if (!draft || !past.length) return;
    set({ draft: withMeta(past[past.length - 1], draft), past: past.slice(0, -1), future: [draft, ...future], dirty: true });
  },
  redo: () => {
    const { draft, past, future } = get();
    if (!draft || !future.length) return;
    set({ draft: withMeta(future[0], draft), past: [...past, draft], future: future.slice(1), dirty: true });
  },
  markSaved: (sent, server) => {
    const { draft } = get();
    if (!draft) return;
    if (content(draft) === content(sent)) set({ draft: server, dirty: false });
    else set({ draft: withMeta(draft, server), dirty: true });
  },
}));
