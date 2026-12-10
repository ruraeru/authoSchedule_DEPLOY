/** 입력칸 아래 오류 한 줄. Field 의 hint 와 같은 모양이고 스크린리더가 바로 읽는다. 입력칸에는 aria-invalid 를 같이 준다 */
export default function FieldError({ children }: { children?: string | false }) {
  return children ? (
    <span role="alert" className="mt-1 block text-xs text-muted">
      {children}
    </span>
  ) : null;
}

export const isEmail = (v: string) => /^\S+@\S+\.\S+$/.test(v.trim());

/** 제출 때: 오류가 있는 첫 입력칸(name 이 오류 키와 같다)으로 간다. 오류가 없으면 true */
export function focusFirstError(form: HTMLFormElement, errors: Record<string, string | boolean>): boolean {
  const first = Object.keys(errors).find((k) => errors[k]);
  if (!first) return true;
  (form.elements.namedItem(first) as HTMLElement | null)?.focus();
  return false;
}
