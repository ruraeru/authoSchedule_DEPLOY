// 이용약관·개인정보 처리방침. shortcut: 법률 전문가 검토 전 초안이다. 유료화 전에 검토받고 고친다.
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { Mark } from '../components/Icon';
import { CONTACT_EMAIL, EFFECTIVE_DATE, OPERATOR, PRIVACY_OFFICER } from '../lib/legal';

const or = (v: string) => v || '준비 중';

export function PublicShell({ children }: { children: ReactNode }) {
  return (
    <div className="min-h-dvh bg-surface">
      <header className="mx-auto flex max-w-3xl items-center justify-between px-5 py-4">
        <Link to="/about" className="flex items-center gap-2.5">
          <Mark size={28} />
          <span className="font-bold">오토스케줄</span>
        </Link>
        <Link to="/login" className="py-0.5 text-sm underline underline-offset-2">
          로그인
        </Link>
      </header>
      <main className="mx-auto max-w-3xl px-5 pb-16">{children}</main>
      <footer className="border-t border-line">
        <div className="mx-auto flex max-w-3xl flex-wrap items-center gap-x-4 gap-y-1 px-5 py-5 text-caption text-muted">
          <span>{OPERATOR}</span>
          <Link to="/terms" className="py-1 underline underline-offset-2">
            이용약관
          </Link>
          <Link to="/privacy" className="py-1 underline underline-offset-2">
            개인정보 처리방침
          </Link>
          <span>문의 {or(CONTACT_EMAIL)}</span>
        </div>
      </footer>
    </div>
  );
}

function Doc({ title, children }: { title: string; children: ReactNode }) {
  return (
    <PublicShell>
      <article className="space-y-6 pt-6 text-sm leading-relaxed [&_h2]:mb-2 [&_h2]:text-base [&_h2]:font-bold [&_li]:ml-5 [&_li]:list-disc [&_td]:border [&_td]:border-line [&_td]:px-3 [&_td]:py-2 [&_td]:align-top [&_th]:border [&_th]:border-line [&_th]:bg-bg [&_th]:px-3 [&_th]:py-2 [&_th]:text-left [&_th]:font-medium">
        <h1 className="text-title font-bold">{title}</h1>
        <p className="text-muted">시행일 {EFFECTIVE_DATE}</p>
        {children}
      </article>
    </PublicShell>
  );
}

export function Terms() {
  return (
    <Doc title="이용약관">
      <section>
        <h2>제1조 (목적)</h2>
        <p>이 약관은 {OPERATOR}(이하 "서비스")이 제공하는 근무표 작성 서비스의 이용 조건과 운영자와 이용자의 권리·의무를 정합니다.</p>
      </section>
      <section>
        <h2>제2조 (용어)</h2>
        <ul>
          <li>회원: 이메일로 가입해 매장을 등록하고 근무표를 만드는 사람(사장님·관리자).</li>
          <li>구성원: 회원이 매장에 등록한 직원·알바생.</li>
          <li>알바생 링크: 구성원이 가입 없이 가능 시간을 내고 확정된 근무표를 보는 주소.</li>
        </ul>
      </section>
      <section>
        <h2>제3조 (가입과 계정)</h2>
        <ul>
          <li>회원은 본인의 이메일로 가입하며, 이 약관과 개인정보 처리방침에 동의해야 합니다.</li>
          <li>비밀번호와 알바생 링크·PIN의 관리 책임은 회원과 구성원 각자에게 있습니다. 링크가 유출되면 회원은 설정에서 새 링크로 바꿀 수 있습니다.</li>
        </ul>
      </section>
      <section>
        <h2>제4조 (서비스 내용)</h2>
        <ul>
          <li>근무표 자동 생성과 편집, 인건비 예상 계산, 근로 기준 점검, 알바생 링크를 제공합니다.</li>
          <li>서비스는 현재 무료이며, 유료 기능을 만들 때는 미리 알리고 동의를 받습니다.</li>
          <li>운영자는 점검·장애·기능 개선을 위해 서비스를 바꾸거나 잠시 멈출 수 있습니다.</li>
        </ul>
      </section>
      <section>
        <h2>제5조 (계산 결과와 법령 점검의 한계)</h2>
        <ul>
          <li>인건비, 주휴수당, 가산수당과 근로 기준 점검 결과는 입력된 정보로 계산한 참고 자료입니다. 실제 임금 지급과 법 준수의 책임은 회원에게 있습니다.</li>
          <li>서비스는 노무·법률 자문이 아닙니다. 판단이 필요한 사안은 노무사 등 전문가에게 확인해 주세요.</li>
          <li>법령이나 최저임금이 바뀌면 반영에 시간이 걸릴 수 있습니다.</li>
        </ul>
      </section>
      <section>
        <h2>제6조 (회원의 의무)</h2>
        <ul>
          <li>회원은 구성원의 개인정보를 서비스에 입력하기 전에 구성원에게 알리고 필요한 동의를 받아야 합니다.</li>
          <li>다른 사람의 계정을 쓰거나, 서비스를 방해하는 방법으로 접속하거나, 자동화된 방법으로 과도하게 요청해서는 안 됩니다.</li>
        </ul>
      </section>
      <section>
        <h2>제7조 (탈퇴와 이용 제한)</h2>
        <ul>
          <li>회원은 설정에서 언제든 탈퇴할 수 있고, 탈퇴하면 매장·구성원·근무표가 모두 삭제됩니다.</li>
          <li>약관을 어기거나 서비스 운영을 해치는 경우 운영자는 이용을 제한할 수 있습니다.</li>
        </ul>
      </section>
      <section>
        <h2>제8조 (책임의 한계)</h2>
        <ul>
          <li>운영자는 고의 또는 중대한 과실이 없는 한, 무료로 제공하는 서비스의 이용으로 생긴 손해에 책임을 지지 않습니다.</li>
          <li>천재지변, 통신 장애 등 운영자가 통제할 수 없는 사유로 생긴 손해에는 책임을 지지 않습니다.</li>
          <li>회원은 중요한 근무표를 이미지로 저장하는 등 따로 보관하는 것이 좋습니다.</li>
        </ul>
      </section>
      <section>
        <h2>제9조 (약관 변경)</h2>
        <p>약관을 바꿀 때는 시행 7일 전(회원에게 불리한 변경은 30일 전)에 서비스 화면에 알립니다. 변경에 동의하지 않으면 탈퇴할 수 있습니다.</p>
      </section>
      <section>
        <h2>제10조 (문의)</h2>
        <p>문의: {or(CONTACT_EMAIL)}</p>
      </section>
    </Doc>
  );
}

export function Privacy() {
  return (
    <Doc title="개인정보 처리방침">
      <p>{OPERATOR}(이하 "서비스")은 개인정보 보호법을 따르며, 처리하는 개인정보와 그 방법을 아래와 같이 알립니다.</p>
      <section>
        <h2>1. 처리하는 개인정보와 목적</h2>
        <div className="overflow-x-auto">
          <table className="w-full min-w-[520px] border-collapse">
            <thead>
              <tr>
                <th>대상</th>
                <th>항목</th>
                <th>목적</th>
              </tr>
            </thead>
            <tbody>
              <tr>
                <td>회원(사장님)</td>
                <td>이름, 이메일, 비밀번호(암호화해 저장), 약관 동의 시각</td>
                <td>가입과 로그인, 비밀번호 재설정, 서비스 안내</td>
              </tr>
              <tr>
                <td>구성원(직원·알바생)</td>
                <td>이름, 전화번호(선택), 시급, 고용 형태, 연소근로자 여부, 근무 가능 요일·파트, 휴무 요청, 근무 배치, PIN(암호화해 저장)</td>
                <td>근무표 작성, 인건비 계산, 근로 기준 점검, 알바생 링크 본인 확인</td>
              </tr>
              <tr>
                <td>모든 접속자</td>
                <td>접속 IP, 접속 기록</td>
                <td>부정 이용 방지(로그인·가입 시도 제한), 장애 대응</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p className="mt-2">주민등록번호, 계좌번호, 건강 정보 등은 수집하지 않습니다. 이름·직함 칸에 적지 말아 주세요.</p>
      </section>
      <section>
        <h2>2. 구성원 정보의 처리 관계</h2>
        <p>구성원의 개인정보는 회원(사장님)이 근무 관리를 위해 입력하거나, 구성원이 알바생 링크에서 직접 입력합니다. 이 정보의 관리 주체는 회원이며, 서비스는 회원의 위탁을 받아 근무표 작성에 필요한 범위에서만 처리합니다. 구성원은 자신의 정보에 대한 열람·정정·삭제를 회원에게 요청할 수 있고, 서비스에 직접 요청해도 회원과 확인한 뒤 처리합니다.</p>
      </section>
      <section>
        <h2>3. 보유 기간과 파기</h2>
        <ul>
          <li>회원이 탈퇴하면 회원 정보와 그 매장의 구성원·근무표를 지체 없이 삭제합니다.</li>
          <li>회원이 구성원을 삭제하면 그 구성원의 정보와 근무 기록을 삭제합니다. 퇴사 처리한 구성원의 지난 근무 기록은 회원이 삭제하거나 탈퇴할 때까지 보관합니다.</li>
          <li>장애 복구용 백업은 매일 만들어 14일 동안 보관한 뒤 삭제합니다. 삭제한 정보도 백업 안에는 최대 14일 동안 남을 수 있습니다.</li>
          <li>접속 기록(IP 포함)은 서버 로그에 남으며, 로그가 정해진 용량을 넘으면 오래된 것부터 삭제됩니다.</li>
        </ul>
      </section>
      <section>
        <h2>4. 제3자 제공과 처리 위탁</h2>
        <ul>
          <li>개인정보를 제3자에게 제공하거나 판매하지 않습니다. 법령에 따라 요구받은 경우는 예외입니다.</li>
          <li>근무표를 "AI로 생성"하도록 고른 경우에만, 구성원의 고용 형태, 직함, 시급, 연소근로자 여부, 근무 가능 시간, 휴무 요청이 운영자가 관리하는 AI 서버로 전송됩니다. 이름과 전화번호는 보내지 않습니다. 기본 자동 생성은 이 전송 없이 동작합니다.</li>
          <li>비밀번호 재설정 메일을 보낼 때 이메일 주소가 메일 발송 서비스로 전달됩니다.</li>
        </ul>
      </section>
      <section>
        <h2>5. 안전하게 지키는 방법</h2>
        <ul>
          <li>비밀번호와 PIN은 복원할 수 없는 방식으로 암호화해 저장합니다.</li>
          <li>모든 통신은 암호화(HTTPS)합니다.</li>
          <li>로그인·가입·PIN 시도 횟수를 제한합니다.</li>
          <li>알바생 링크에서는 시급과 전화번호를 보여 주지 않습니다.</li>
        </ul>
      </section>
      <section>
        <h2>6. 이용자의 권리</h2>
        <p>회원은 설정에서 자신의 정보와 구성원 정보를 열람·수정·삭제하고 탈퇴할 수 있습니다. 그 밖의 요청은 아래 문의처로 보내 주시면 지체 없이 처리합니다.</p>
      </section>
      <section>
        <h2>7. 쿠키</h2>
        <p>로그인 상태를 유지하기 위한 필수 쿠키만 사용합니다. 광고·분석용 쿠키는 쓰지 않습니다.</p>
      </section>
      <section>
        <h2>8. 개인정보 보호책임자</h2>
        <ul>
          <li>책임자: {or(PRIVACY_OFFICER)}</li>
          <li>문의: {or(CONTACT_EMAIL)}</li>
        </ul>
        <p className="mt-2">개인정보 침해에 대한 상담은 개인정보침해신고센터(국번 없이 118), 개인정보분쟁조정위원회(1833-6972)에서도 받을 수 있습니다.</p>
      </section>
      <section>
        <h2>9. 방침 변경</h2>
        <p>이 방침을 바꿀 때는 시행 7일 전에 서비스 화면에 알립니다.</p>
      </section>
    </Doc>
  );
}
