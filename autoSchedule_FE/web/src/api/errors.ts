// 서버·네트워크 오류를 사용자에게 보일 한국어 문장으로 바꾼다
export const NETWORK_MSG = '서버에 연결할 수 없습니다. 인터넷 연결을 확인해 주세요.';
const SERVER_MSG = '서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.';
const RATE_MSG = '요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.';

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

/** 응답 본문에서 쓸 만한 메시지를 꺼낸다. JSON이면 message, HTML·빈 값이면 없음 */
function usable(text: string): string {
  const t = text.trim();
  if (!t || t.startsWith('<')) return '';
  if (t.startsWith('{') || t.startsWith('[')) {
    try {
      const m = (JSON.parse(t) as { message?: unknown } | null)?.message;
      return typeof m === 'string' ? m.trim() : '';
    } catch {
      // JSON이 아니면 일반 텍스트로 본다
    }
  }
  return t;
}

export function errorMessage(status: number, body: string): string {
  const msg = usable(body);
  if (msg) return msg;
  if (status === 429) return RATE_MSG;
  if (status >= 500) return SERVER_MSG;
  return `요청을 처리하지 못했습니다. (${status})`;
}

export async function failure(res: Response): Promise<ApiError> {
  return new ApiError(res.status, errorMessage(res.status, await res.text().catch(() => '')));
}

/** fetch 실패(오프라인, 서버 꺼짐)를 한국어 오류로 바꾼다 */
export const netFetch = (url: string, init?: RequestInit) =>
  fetch(url, init).catch(() => {
    throw new ApiError(0, NETWORK_MSG);
  });
