# 오토스케줄 (autoSchedule)

카페·매장 사장님용 근무표 자동 생성 서비스. 직원(유동 출퇴근)과 알바생(파트 단위)을 한 달 단위로 배치한다.
기획: `오토스케줄_기획서.md`, 요구사항·API 초안: `PRD.md`. 사용자와는 한국어로 대화한다.

## 구조
- `web/` — React 18 + Vite 6 + TypeScript + Tailwind v4 + react-query + zustand + @dnd-kit, 테스트는 vitest.
- 백엔드: 옆 폴더 `../autoSchedule_BE`(Spring Boot). 프론트는 항상 백엔드로 요청한다(`src/api/index.ts`, `src/api/auth.ts`). 브라우저 mock 모드는 없앴다. vite dev 서버가 `/api`를 localhost:8080으로 프록시한다.
  - 로컬 연동: 백엔드를 먼저 띄우고(`../autoSchedule_BE/CLAUDE.md`) `npm run dev`.
  - 인증: 백엔드가 HttpOnly 쿠키(access 30분, refresh 14일)를 준다. `http()`는 401이면 `/api/auth/refresh`를 한 번(동시 요청끼리 공유) 부르고 재시도, 실패하면 로그아웃시킨다. 로그아웃 버튼은 `/api/auth/logout`을 부르고 react-query 캐시를 비운다. 로그인·가입 성공 때도 캐시를 비운다.
  - Docker 배포: `web/Dockerfile`(빌드 → nginx, `/api`는 `BACKEND_URL`로 프록시, `web/nginx.conf.template`). 두 레포 옆의 `../docker-compose.yml`이 백엔드 compose를 include하고 `web`(포트 3002)을 더한다. 백엔드는 8082.
  - 백엔드는 프론트 타입(`types.ts`) 그대로 주고받는다. 매장의 `sizeMode`·파트별 `required`도 저장한다.

## 명령 (web/ 에서)
- `npm run dev` / `npm run build` (`tsc -b && vite build`) / `npm test` (vitest)
- 검증 순서: `npx tsc -b` → `npx vitest run` → `npx vite build`

## 데이터
- 사업장 규모: `store.sizeMode`(`AUTO`|`UNDER_5`|`OVER_5`)가 설정값이고, `store.size`는 `sizeOf`(`lib/rules.ts`)로 구한 실제 적용값이다. `AUTO`면 등록 구성원 수로 정한다.
- 예시 데이터는 앱에 없다. 테스트 전용 `src/lib/__tests__/fixtures.ts`(카페 커푸치노 성수점, 2026-11-02 주).
- 매장 기본값: `src/api/defaults.ts`.
- 구성원:
  - 근무 파트: 평일·주말 구분이 없다. 시작 시각 순으로 정렬한다(`sortParts`, `api.getStore`).
  - 생성된 근무(고정 근무, 고정 근무 채우기, 자동·AI 생성)는 날짜 → 시작 시각 순이다(`sortShifts`).
  - 알바생: `availableParts[요일][]`(0=월)는 그 요일에 일할 수 있는 파트다. 자동 생성(서버)은 이 안에서 파트별 필요 인원만 고른다. 고른다고 반드시 배치하지는 않는다. 에디터의 "고정 근무 채우기"(`fixedShifts`)만 고른 칸을 전부 채운다.
  - 달별 가능 시간(이번 달만 다른 가능 시간): `monthParts`(`{"2027-01": string[][]}`, 없을 수 있다)에 그 달 표가 있으면 그 달 날짜에는 `availableParts` 대신 그 표만 쓴다. 휴무 요청은 그 위에 그대로 적용된다. 읽는 곳은 `lib/rules.ts`의 `partsOn(st, date)`·`partsTable(st, 달)` 하나다(`canWork`·R-01, `fixedShifts`·`autoFill`, `sortByPart`). `availableParts`를 직접 읽는 곳은 표를 고치는 화면(구성원 폼, 알바생 링크)뿐이어야 한다.
    - 알바생 링크 "가능 시간" 탭: "기본(매달 같게)"과 이번 달·다음 두 달 중에서 고른다. 달을 고르고 제출하면 `PUT /me/availability`에 `month`가 붙어 그 달 표만 생기고, "기본으로 되돌리기"는 `DELETE /me/availability/{YYYY-MM}`(`portal.removeMonth`)다.
    - 구성원 폼: 같은 표 위의 달 선택으로 보고 고치고 되돌린다. 달 표를 고쳤을 때만 저장에 `monthParts` 전체를 보낸다(빠진 달은 서버가 지운다). 안 고쳤으면 빼고 보내 서버의 달 표를 그대로 둔다. 구성원 표의 "가능 시간" 열은 이번 달부터의 달을 "제출 12/9 · 1월 따로"로, 자동 생성 화면은 고른 달에 그 달 표가 있는 알바생 수를 보여준다.
  - 직원: `workHours`는 요일별 `{start,end}|null` 배열(고정 근무)이다.
  - 공제 방식: `deductionType`(`NONE`|`BUSINESS_3_3`|`INSURANCE_4`, 직원·알바생 공통, 옛 백엔드엔 없을 수 있어 optional). 새 구성원은 `NONE`. 값이 없는 구성원은 폼에서 "없음"으로 보이고, 고르지 않고 저장하면 필드가 빠져 서버 값이 그대로다. 이름표는 `lib/payroll.ts` `DEDUCTION_LABELS` 하나(구성원 폼·급여 표·알바생 명세서). 공제 금액은 서버가 계산한다(3.3%: 소득세 3%+지방소득세 10%, 4대보험: 2026 근로자 부담 요율, 근로소득세 제외, 10원 미만 절사).
  - 휴무 요청: `daysOff`(`YYYY-MM-DD` 배열, 직원·알바생 공통). 그 날은 `canWork`가 false라 R-01 오류가 나고, `fixedShifts`·백엔드 미리 채우기·AI 생성·템플릿 적용이 근무를 넣지 않는다. 예전 데이터에는 값이 없을 수 있어 `isDayOff`로 읽는다.
- 근무표는 달력 기준 한 달(1일~말일)이다. 화면은 주(월~일) 탭으로 나눈다(`weeksOf`).

## 근무표 생성
- **자동 생성(기본):** `POST /api/schedules/generate`에 `engine: 'RULE'`(생략해도 RULE). 서버의 규칙 생성기가 1초 안에 만들고, 못 채우면 422와 한국어 메시지를 준다. 결과 요약은 `aiComment`(에디터에서 "자동 생성 결과")에 담긴다. 근무표 `engine`이 `RULE`이면 목록·패널에서 "AI" 대신 "자동 생성"으로 부른다. 다시 생성은 그 근무표의 engine을 그대로 쓴다.
- **AI 생성(선택):** `engine: 'AI'`. 생성 화면의 "AI로 생성" 체크 때만 쓰고, 긴 진행률 화면도 이때만 뜬다. 백엔드 파이프라인이 프롬프트·검증·저장을 하고 Ollama 호환 서버(qwen)를 부른다(`../autoSchedule_BE`의 `OllamaClient`). 알바생도 AI가 배치하고, 규칙 위반 줄은 백엔드가 버린다.
- **규칙 기반 생성:**
  - `fixedShifts`(`src/lib/rules.ts`): 고정 근무(직원 요일별 시각, 알바생 고른 파트)를 깐다. 에디터의 "고정 근무 채우기"가 쓴다(서버 자동 생성기가 아니다). 직접 만들기의 미리 채우기는 백엔드 `prefillFixed`가 같은 규칙으로 한다.
  - `autoFill`(`src/lib/autofill.ts`): 에디터의 "고정 근무 채우기". 기존 근무는 유지하고 고정 근무만 더한다. 필요 인원으로 사람을 더 넣지 않는다.
  - 필요 인원은 파트별 `required`이고, 겹치는 파트는 더한다(`requiredAt`).
- 규칙 엔진: `src/lib/rules.ts`(`validate`, `canWork`, `hoursOn`, 휴게 계산). 규칙 위반(`severity: error`)이 있는 근무 블록은 주간·일간 보기에서 빨간 테두리와 사유(`title`, 스크린리더 문구)로 표시한다(`lib/issues.ts` `errorsByShift`). 돈 계산은 프론트에 없다(아래 인건비). 부족/충족 평가 UI는 의도적으로 뺐다. 대시보드 배지는 건수만 보여준다. 에디터는 인원이 모자란 날(S-01)을 표 머리·날짜 버튼·한 달 칸에 "부족"으로 표시한다(`WeekGrid.tsx` `ShortMark`).

## 화면 (라우트 → 파일)
- 로그인·회원가입: `/login`·`/signup` → `pages/Auth.tsx`. 로그인 가드는 `components/Layout.tsx`.
- 매장 설정 마법사: `/onboarding` → `pages/Onboarding.tsx`. 가입 직후에만 보낸다(`Auth.tsx`). 3단계(매장·영업시간 → 사업장 규모 → 근무 파트·필요 인원), 저장하면 `/staff`로 간다. "나중에 설정"을 누르면 백엔드가 만든 기본 매장으로 시작한다. 사이드바 없이 뜨고 로그인 가드는 화면 안에 있다.
- 대시보드: `/` → `pages/Dashboard.tsx`. 오늘 근무 띠(`components/TodayStrip.tsx`, 640px 미만은 목록), 통계 띠, 주간 근무 현황(직원 먼저, 알바생은 파트 색). 제목 옆 배지로 규칙 위반 건수(`severity: error`)와 인원 부족 날 수(S-01)를 보여준다.
- 근무표 목록: `/schedules` → `pages/Schedules.tsx`. 행마다 삭제 버튼(확인 창, `api.deleteSchedule`).
- 자동 생성: `/schedules/new` → `Generate.tsx`. 기본은 규칙 생성(즉시), "AI로 생성"을 켜면 진행률 막대(걸린 시간으로 추정)를 띄운다.
- 직접 만들기: `/schedules/manual` → `CreateSchedule.tsx`.
  - "지난달 근무표 복사" 체크: 고른 달의 앞 달 근무표가 목록에 있을 때만 켤 수 있고, `api.copyPreviousMonth(periodStart)`(`POST /templates/copy-previous-month`)로 앞 달 첫 온전한 주(월~일)를 한 달에 반복한 작성 중 근무표를 만든다.
- 에디터: `/schedules/:id` → `pages/schedule/ScheduleEditor.tsx`.
  - 처음 여는 보기는 1024px 이상이면 인원별, 미만이면 주간 목록(`WeekListView`, 날짜별 세로 목록, 끌어 옮기기 없음)이다(주간 표가 가로로 넘쳐서).
  - 보기: 한 달(`MonthView`), 파트별, 인원별, 일간(06–24시, 익일 마감·자정 넘는 근무가 있으면 그 시각까지 늘림). 인원별 보기의 알바생은 고정 근무 파트 순서로 나열한다(`sortByPart`).
  - 기능: 전월·익월 이동, 고정 근무 채우기, 근무 추가·수정 창(`ShiftDialog`), 근무표 삭제(옆 패널, 확인 후 목록으로).
  - 옆 패널(모든 보기): 집계, 인건비 한 블록(`GET /api/schedules/{id}/report`: 총 근무시간·기본급·주휴·가산·합계·공제 합계·실지급 합계(`summary.totalDeductions`·`totalNetPay`, 없으면 줄을 숨김)·주휴 대상·최저임금 미만자·"공제 미설정 N명: 이름…"(`deductionUnset`, 구성원 화면 링크)·경고. 저장된 근무표 기준이라 저장·확정 때 다시 불러오고, 저장 안 된 편집이 있으면 "저장하면 다시 계산됩니다"를 띄운다), 자동 생성 결과/AI 브리핑(`aiComment`), 이미지 저장·템플릿 저장·다시 생성(자동·AI로 만든 근무표만, 새 초안을 만든다)·삭제.
  - 급여 내보내기: 인건비 블록의 "급여 내보내기" → `PayrollDialog.tsx`(넓은 `Modal wide`, 표는 창 안에서 가로로 민다). report의 `workers`(사람별 줄: 지급 항목 뒤에 공제 방식·소득세·지방소득세·국민연금·건강보험·장기요양·고용보험·공제 합계·실지급액)와 `summary`(합계 줄)를 그대로 보여주고, `deductionUnset`이 있으면 "공제 미설정 N명"을 띄우고 "CSV 내려받기"로 `급여_2027-01_매장이름.csv`를 만든다. CSV는 `lib/payroll.ts`가 `lib/csv.ts`로 만든다(UTF-8 BOM, CRLF, 따옴표 처리, `= + - @ 탭 CR`로 시작하는 글자 앞에 `'`, 금액은 정수·시간은 소수 둘째 자리). 숫자를 옮기기만 하고 계산하지 않는다: 합계 줄도 서버 `summary` 값이고 summary에 없는 칸(시급·근무일수·연차시간·공제 항목별)은 비운다. 옛 백엔드 응답처럼 공제 필드가 없으면 공제 열을 비운다. 저장된 근무표 기준이라 저장 안 된 편집이 있으면 창에도 "저장하면 다시 계산됩니다"를, 확정 전이면 "아직 확정하지 않은 근무표입니다"를 띄운다.
  - 인건비 출처: 서버 한 곳. 근무표 응답의 `totals`(대시보드·목록, 옛 백엔드엔 없을 수 있어 optional)와 report `summary`는 같은 값이다. `lib/rules.ts`는 시간 기반 규칙 검증만 하고 금액을 계산하지 않는다. 최저임금은 report의 `minimumWage`(월 기준)를 우선하고 없으면 `store.minimumWage`.
- 직원·알바생 관리: `/staff` → `pages/Staff.tsx`. 알바생은 "가능한 근무 파트" 표(행=파트, 열=요일), 직원은 요일별 고정 근무 시각. 폼의 "공제" 선택(없음 / 3.3% 사업소득 / 4대보험)이 `deductionType`이다.
- 알바생 링크: `/s/:code` → `pages/Portal.tsx`. 사이드바·사장님 로그인 없이 뜬다. 이름 선택 → PIN 4자리(처음이면 정한다) → 내 근무 / 전체 근무표(확정본만) / 가능 시간 제출 / 급여 명세서. 토큰은 `localStorage`의 `worker:{code}`에 두고 `api/portal.ts`가 헤더로 보낸다. 사장님 쪽은 `components/ShareLink.tsx`(구성원 화면, 확정된 근무표 편집기)에서 링크와 단체방용 안내 문구를 복사하고 링크를 교체하며(매장 이름이 기본값이면 바꾸라고 알린다), 구성원 표의 "가능 시간" 열과 대시보드 배지로 제출 여부를 본다.
  - 급여 명세서 탭(`Portal.tsx` `Payslips`): `portal.payslipMonths`(`GET /me/payslips`, 내 근무가 있는 확정 근무표의 달, 최신 먼저)에서 달을 고르고 `portal.payslip`(`GET /me/payslips/{YYYY-MM}`)으로 그 달 report의 내 줄을 받아 실지급액·근무(시급·일수·시간)·지급 항목·공제 항목(방식별: 3.3%는 소득세·지방소득세, 4대보험은 네 보험)·`notes`를 보여준다. 공제 `NONE`(또는 값 없음)이면 "공제 없음(사장님이 공제 방식을 정하지 않았어요)". 숫자는 전부 서버 값이다.
  - 변경 알림: 확정된 근무표를 에디터에서 고쳐 저장하면 응답의 `changedWorkers`(바뀐 사람 수)로 표 위에 "N명의 근무가 바뀌었습니다…" 한 줄을 띄운다. 알바생 화면은 `GET /schedules`의 `changes`(본인 것, 최근 14일)를 "내 근무" 탭 맨 위 "근무가 바뀌었습니다" 블록(`Portal.tsx` `Changes`)으로 보여준다. 읽음 처리는 없다.
  - 대타 요청: 알바생은 "내 근무" 각 줄의 "대타 요청"(사유는 선택, 100자)으로 내고, 낸 근무에는 "대타 요청함 · 취소"가 뜬다. 처리 결과(승인됨·거절됨·근무 변경됨)는 목록 위 "대타 요청 결과"에 2주 동안 보인다(`Portal.tsx` `Mine`, `GET /schedules`의 `coverRequests`, `portal.requestCover`·`cancelCover`). 사장님은 대시보드 제목 옆 "대타 요청 N건" 배지와 `components/CoverRequests.tsx` 카드에서 본다(`useCoverRequests`, `GET /api/cover-requests`). "넘기기"를 누르면 받을 수 있는 사람이 버튼으로, 못 받는 사람은 이유와 함께 글로 나오고, 고르면 확정된 근무표가 바뀌며 두 사람에게 변경 알림이 남는다. "거절"은 근무표를 건드리지 않는다. 근무가 다른 경로로 바뀐 요청은 서버가 닫아 목록에서 사라진다.
  - 출퇴근 기록: 알바생은 "내 근무"의 오늘 근무 줄에서 "출근"·"퇴근"을 한 번씩 누른다(`GET /schedules`의 `attendance`에 든 근무에만 버튼이 뜬다. 자정을 넘겨 끝난 어제 근무도 퇴근 전이면 남는다(그 줄에는 "대타 요청"이 없다: 오늘 이후 근무에만 뜬다). 대시보드 "오늘 출퇴근"에도 아직 근무 중인 어제 근무가 남는다. 퇴근은 확인 창을 한 번 거친다. `portal.clockIn`·`clockOut`). 위치·기기 확인은 없고 화면에도 그런 말을 쓰지 않는다. 사장님은 대시보드 "오늘 근무" 카드 아래 "오늘 출퇴근"(`useAttendanceToday`, 1분마다 다시 읽음)과, 확정된 근무표 에디터 옆 패널의 "출퇴근 기록" → `pages/schedule/AttendanceDialog.tsx`(넓은 `Modal wide`, 표는 창 안에서 가로로 민다)에서 본다. 줄마다 시각을 고쳐 저장하거나 지우고("수정됨" 표시), CSV(`출퇴근_2027-01_매장이름.csv`)를 내려받는다. 상태·지각·실근무 분은 전부 서버 값이고(`lib/attendance.ts`는 표·CSV 모양으로 옮기기만 한다), 급여 계산에는 쓰지 않는다. CSV 규칙(BOM, CRLF, 따옴표, 수식 막기)과 내려받기는 급여와 같이 `lib/csv.ts`를 쓴다.
- 공개 페이지(로그인 없이): `/about` 소개(`pages/Landing.tsx`, 로그아웃 상태로 `/`에 오면 여기로 보낸다. 화면 그림은 `public/preview.jpg`: 예시 데이터로 찍은 인원별 보기라 표 모양이 바뀌면 다시 찍는다), `/terms`·`/privacy`(`pages/Legal.tsx`, 운영자·문의처는 `lib/legal.ts`), `/forgot-password`·`/reset-password?token=`(`pages/Reset.tsx`). 가입 화면은 약관 동의 체크가 있어야 제출된다.
- 계정: 매장 설정 아래 `pages/settings/AccountCard.tsx`(비밀번호 변경, 회원 탈퇴). 둘 다 끝나면 화면도 로그아웃한다.
- 매장 여러 개(계정당 5개): 고른 매장 id는 `store/currentStore.ts`(zustand, localStorage `autoschedule-store`)에 있고 `http()`(`api/index.ts`)가 `X-Store-Id` 헤더로 보낸다. 값이 없으면(매장이 하나인 계정은 늘 없다) 헤더도 없고 서버가 첫 매장을 쓴다. `api/auth.ts`와 `api/portal.ts`는 `http()`를 쓰지 않아 헤더가 붙지 않는다.
  - 매장을 바꾸는 길은 `switchStore(id, 주소)` 하나다. 화면을 통째로 다시 띄워 react-query 캐시와 편집 중이던 근무표를 함께 버린다. 다른 매장으로 갈 때는 번호를 주소(`?store=번호`)에 실어 보내고 새 화면이 받아 저장한 뒤 주소에서 지운다: 떠나기를 취소한 탭이 예전 화면으로 새 매장에 저장하지 않게. 탭마다 메모리 값으로 요청하므로 두 탭이 서로 다른 매장을 볼 수 있다.
  - 사람이 바뀌면(`useAuth.setUser`의 이메일이 달라지면: 로그인·로그아웃·탈퇴) 선택을 지운다. 서버가 고른 매장을 404 `STORE_GONE` 문장(백엔드 `CurrentStore.NOT_FOUND`와 같아야 한다)으로 답하면 선택을 지우고 대시보드로 한 번 다시 띄운다.
  - 화면: 사이드바·위 띠의 로고·매장 이름은 매장이 둘 이상일 때만 전환 메뉴(`components/StoreSwitcher.tsx`: 이름·지점 두 줄 버튼, 누르면 매장 목록과 "매장 추가·관리" 링크, Esc·바깥 클릭으로 닫힘)가 된다(`components/Layout.tsx`, `useStores`). 이름·지점이 같은 매장은 만든 순서로 둘째부터 " (2)"를 붙인다(`lib/stores.ts` `storeLabels`). 매장 추가와 "이 매장 삭제"(비밀번호 확인, 매장이 하나면 숨김)는 매장 설정의 `pages/settings/StoresCard.tsx`에 있고, 추가하면 새 매장으로 바꿔 `/onboarding` 마법사를 연다. 같은 화면의 매장 설정에 저장 안 한 변경(`Settings.tsx` `dirty`)이 있으면 추가 전에 확인 창을 띄운다.
- 이메일 인증(막지 않는다, 안내만): `user.emailVerified === false`일 때만 `components/VerifyNotice.tsx`가 본문 맨 위에 테두리만 있는 한 줄(주소, "인증 메일 다시 보내기")을 띄운다. 값이 없는 예전 세션에는 띄우지 않는다. 인증 전이거나 값이 없으면 `GET /api/account`로 다시 읽어(창에 돌아올 때마다) 인증됐으면 줄이 사라진다. 메일 링크는 공개 페이지 `/verify-email?token=`(`pages/VerifyEmail.tsx`, `Reset.tsx`의 `Shell`)이 받고, 열리면 토큰을 한 번만 보낸다(`auth.verifyEmail`이 토큰별로 요청을 기억한다: StrictMode 두 번 호출 대비). 계정 카드의 이메일 옆에 인증됨/인증 전을 보여준다.
- 퇴사 처리: 구성원 폼의 "퇴사 처리/퇴사 취소". `useStaff()`는 재직자만, `useAllStaff()`는 퇴사자 포함이다. 근무표 화면은 `staffFor(all, schedule)`로 그 표에 근무가 남은 퇴사자만 더 보여준다.
- 템플릿: `/templates`.
- 홈 화면 추가: `public/manifest.webmanifest`와 아이콘(`icon-*.png`, `apple-touch-icon.png`, `Mark` 그림으로 만든 것). `start_url`이 없어 추가한 그 주소(알바생 링크 포함)로 열린다. 서비스 워커는 없다.
- 이미지 저장: 모든 보기에서 된다. 화면 밖에 1100px 너비로 그린 복사본을 찍는다(`ScheduleEditor.tsx` `exportName`).
- 매장 설정: `/settings` → `pages/Settings.tsx`. 입력칸(`InfoRows`, `SizeRows`, `PartsCard`)과 `storeError`는 `pages/settings/fields.tsx`에 있고 마법사와 같이 쓴다. 영업시간은 평일과 주말·공휴일을 따로 정하고, "익일" 버튼으로 다음 날 새벽 마감을 고른다(종료를 24시 넘겨 저장: `26:00` = 익일 02:00, 최대 24시간). 근무 파트는 개수 제한 없이 추가할 수 있고, 파트도 같은 "익일" 버튼으로 다음 날 새벽에 끝낼 수 있다(`NextDayRange`, 예: 야간 `22:00–30:00`, 최대 24시간). 사업장 규모는 자동/5인 미만/5인 이상 중에서 고르고, 수동으로 바꿀 때는 확인 창을 띄운다.

## 디자인 시스템 (파스텔)
- Figma 파일 `H3pigmb77AZ88qmzl6PW5n`:
  - "Design System" 페이지: 변수 `DS Primitives`·`DS Semantic`, 글자 스타일 `DS/*`, 컴포넌트, Foundations 안내.
  - "디자인 시안" 페이지의 섹션 "DS 적용 화면 (파스텔)": 18개 화면의 기준 디자인.
  - 원본 페이지 "오토스케줄 Web": 예전 디자인을 웹 코드 기준으로 옮긴 화면.
- 코드 토큰: `web/src/index.css` `@theme`, Figma 변수와 1:1로 대응한다.
- 참고 문서: `DESIGN.md`(awesome-design-md의 Notion 분석). 간격·글자 크기·컴포넌트 구성을 정할 때 참고한다. 아래 원칙이나 `@theme` 토큰과 어긋나면(예: 보라 primary) 이 문서의 원칙과 토큰이 우선이다.
- 원칙:
  - 메뉴·카드·버튼 같은 틀은 무채색이다. `brand`는 검정이고, 선택 표시는 회색 알약(`brand-subtle`)이다.
  - 색은 근무 데이터에만 쓴다. 오픈=버터, 미들=민트, 마감=스카이, 직원=피치. 파스텔 바탕(`*-bg`)에 같은 계열 진한 글자를 쓴다. 미정은 점선, 연차는 회색, 경고는 연빨강이다.
  - 검정(primary) 버튼은 화면당 하나다. 버튼은 알약 모양, 카드는 둥글기 20에 1px 테두리이고 그림자가 없다. 그림자는 모달에만 쓴다.
  - 통계는 아이콘 없는 띠(`StatStrip`)로 보여준다. 아이콘 칩, 그라데이션, 보라·인디고 계열은 쓰지 않는다.
  - 화면 틀: 회색 사이드바 위에 흰 시트 본문을 둔다(8px 인셋, 둥글기 16).
  - 1024px 미만에서는 사이드바 대신 위에 매장 띠, 아래에 고정 탭(`components/Layout.tsx`)을 쓴다. 본문은 탭에 가리지 않게 아래를 띄운다.
  - 글자 크기·둥글기·그림자는 `@theme` 토큰을 쓴다: `text-micro`(11)·`text-caption`(13)·`text-title`(22)·`text-display`(28), `rounded-control`(10)·`rounded-card`(20), `shadow-modal`. `text-[13px]` 같은 임의 값을 새로 쓰지 않는다.
- 공통 UI: `components/ui.tsx`, 아이콘·마크: `components/Icon.tsx`(lucide 경로를 코드에 직접 넣음, 의존성 없음).
- Tailwind 주의: `w-full`이 다른 너비 클래스를 이긴다. 너비를 따로 줄 때는 `inputBase`(w-full 없음)를 쓴다.

## 알려진 단순화 (`shortcut:` 주석)
- 공휴일은 2026·2027년만 하드코딩돼 있다(`lib/time.ts`). 해마다 다음 해를 추가해야 한다.
- 익일 마감은 영업시간과 파트만 된다. 직원 고정 근무 시각은 24:00까지만 고른다. 백엔드도 `26:00` 표기를 그대로 받는다(`util/TimeCodec`).
- 상시 근로자 수를 등록 구성원 수로 본다. 법 기준은 직전 1개월 평균 인원이다(`lib/rules.ts` `sizeOf`).
- 생성 진행률은 실제 진행이 아니라 시간 기반 추정이다(`Generate.tsx`).
- `web/README.md`는 예전 내용이 남아 있어 최신이 아니다.

## 작업 방식
- git: 보통 기능 브랜치(`feat/...`)에서 커밋·푸시한다. 머지를 요청받으면 `gh pr create`로 PR을 올리고 `gh pr merge --rebase --delete-branch`로 머지한다. main에 직접 머지하거나 푸시하지 않는다. PR을 만든 직후에는 GitHub가 머지 가능 여부를 아직 계산하지 못해 `gh pr merge`가 실패할 수 있으니 몇 초 뒤 다시 시도한다.
- "커밋푸시해"는 기능 브랜치에 커밋·푸시까지, "머지해"는 PR 생성과 머지까지 한다. 머지 뒤 로컬은 main으로 돌아온다. 커밋 메시지는 한국어이고, 끝에 `Co-Authored-By` 줄을 붙인다.
- 커밋 전에 `.env*`가 포함되지 않았는지, 키 문자열이 없는지 확인한다.
- 화면 확인: 이 기기에는 Chrome이 없지만 Docker는 있다. `npx vite --port 5199`를 띄우고 `mcr.microsoft.com/playwright` 이미지(`--network host`)에서 Playwright 스크립트로 스크린샷을 찍는다. `/api/`로 시작하는 요청만 가로채 `src/lib/__tests__/fixtures.ts` 데이터로 응답하고(`**/api/**` 패턴은 `src/api/*.ts` 모듈까지 막는다), localStorage `autoschedule-session`에 사용자를 넣으면 로그인 없이 화면이 뜬다. 실제 백엔드를 거친 동작은 이 방법으로 확인되지 않는다.
