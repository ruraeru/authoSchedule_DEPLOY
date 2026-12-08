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
  - 생성된 근무(고정 근무, 자동 채우기, AI 생성)는 날짜 → 시작 시각 순이다(`sortShifts`).
  - 알바생: `availableParts[요일][]`(0=월)는 고정 근무 파트다. 고른 칸에는 반드시 배치한다.
  - 직원: `workHours`는 요일별 `{start,end}|null` 배열(고정 근무)이다.
  - 휴무 요청: `daysOff`(`YYYY-MM-DD` 배열, 직원·알바생 공통). 그 날은 `canWork`가 false라 R-01 오류가 나고, `fixedShifts`·백엔드 미리 채우기·AI 생성·템플릿 적용이 근무를 넣지 않는다. 예전 데이터에는 값이 없을 수 있어 `isDayOff`로 읽는다.
- 근무표는 달력 기준 한 달(1일~말일)이다. 화면은 주(월~일) 탭으로 나눈다(`weeksOf`).

## 근무표 생성
- **AI 생성:** `POST /api/schedules/generate`. 백엔드 파이프라인이 프롬프트·검증·저장을 하고 Ollama 호환 서버(qwen)를 부른다(`../autoSchedule_BE`의 `OllamaClient`). 알바생도 AI가 배치하고, 규칙 위반 줄은 백엔드가 버린다.
- **규칙 기반 생성:**
  - `fixedShifts`(`src/lib/rules.ts`): 고정 근무(직원 요일별 시각, 알바생 고른 파트)를 깐다. 에디터의 자동 채우기가 쓴다. 직접 만들기의 미리 채우기는 백엔드 `prefillFixed`가 같은 규칙으로 한다.
  - `autoFill`(`src/lib/autofill.ts`): 에디터의 "자동 채우기". 기존 근무는 유지하고 고정 근무만 더한다. 필요 인원으로 사람을 더 넣지 않는다.
  - 필요 인원은 파트별 `required`이고, 겹치는 파트는 더한다(`requiredAt`).
- 규칙 엔진: `src/lib/rules.ts`(`validate`, `canWork`, `hoursOn`, 휴게 계산). 규칙 위반(`severity: error`)이 있는 근무 블록은 주간·일간 보기에서 빨간 테두리와 사유(`title`, 스크린리더 문구)로 표시한다(`lib/issues.ts` `errorsByShift`). 부족/충족 평가 UI는 의도적으로 뺐다. 대시보드 배지는 건수만 보여준다.

## 화면 (라우트 → 파일)
- 로그인·회원가입: `/login`·`/signup` → `pages/Auth.tsx`. 로그인 가드는 `components/Layout.tsx`.
- 매장 설정 마법사: `/onboarding` → `pages/Onboarding.tsx`. 가입 직후에만 보낸다(`Auth.tsx`). 3단계(매장·영업시간 → 사업장 규모 → 근무 파트·필요 인원), 저장하면 `/staff`로 간다. "나중에 설정"을 누르면 백엔드가 만든 기본 매장으로 시작한다. 사이드바 없이 뜨고 로그인 가드는 화면 안에 있다.
- 대시보드: `/` → `pages/Dashboard.tsx`. 오늘 근무 띠(`components/TodayStrip.tsx`), 통계 띠, 직원 근무 현황. 제목 옆 배지로 규칙 위반 건수(`severity: error`)와 인원 부족 날 수(S-01)를 보여준다.
- 근무표 목록: `/schedules` → `pages/Schedules.tsx`. 행마다 삭제 버튼(확인 창, `api.deleteSchedule`).
- AI 생성: `/schedules/new` → `Generate.tsx`. 진행률 막대는 걸린 시간으로 추정한다.
- 직접 만들기: `/schedules/manual` → `CreateSchedule.tsx`.
- 에디터: `/schedules/:id` → `pages/schedule/ScheduleEditor.tsx`.
  - 처음 여는 보기는 1024px 이상이면 인원별, 미만이면 일간이다(주간 표가 가로로 넘쳐서).
  - 보기: 한 달(`MonthView`), 파트별, 인원별, 일간(06–24시, 익일 마감·자정 넘는 근무가 있으면 그 시각까지 늘림). 인원별 보기의 알바생은 고정 근무 파트 순서로 나열한다(`sortByPart`).
  - 기능: 전월·익월 이동, 자동 채우기, 근무 추가·수정 창(`ShiftDialog`), 근무표 삭제(옆 패널, 확인 후 목록으로).
  - 옆 패널(모든 보기): 집계, 인건비 리포트(`GET /api/schedules/{id}/report`, 저장된 근무표 기준이라 저장·확정 때 다시 불러온다), AI 브리핑, 이미지 저장·템플릿 저장·다시 생성(AI로 만든 근무표만, 새 초안을 만든다)·삭제.
- 직원·알바생 관리: `/staff` → `pages/Staff.tsx`. 알바생은 근무 파트 표(행=파트, 열=요일), 직원은 요일별 고정 근무 시각.
- 템플릿: `/templates`.
- 매장 설정: `/settings` → `pages/Settings.tsx`. 입력칸(`InfoRows`, `SizeRows`, `PartsCard`)과 `storeError`는 `pages/settings/fields.tsx`에 있고 마법사와 같이 쓴다. 영업시간은 평일과 주말·공휴일을 따로 정하고, "익일" 버튼으로 다음 날 새벽 마감을 고른다(종료를 24시 넘겨 저장: `26:00` = 익일 02:00, 최대 24시간). 근무 파트는 개수 제한 없이 추가할 수 있다. 사업장 규모는 자동/5인 미만/5인 이상 중에서 고르고, 수동으로 바꿀 때는 확인 창을 띄운다.

## 디자인 시스템 (Notion 스타일)
- 기준 문서: `DESIGN.md`(awesome-design-md의 Notion 분석). 색·글자·둥글기·컴포넌트 모양은 이 문서를 따른다. 예전 Figma 파일 `H3pigmb77AZ88qmzl6PW5n`의 파스텔 시안은 더 이상 기준이 아니다.
- 코드 토큰: `web/src/index.css` `@theme`. 이름은 역할(`bg`, `surface`, `line`, `ink`, `muted`, `brand` …), 값은 `DESIGN.md`의 `colors`·`rounded`·`typography`다.
- 원칙:
  - 보라(`brand`, #5645d4)는 화면의 주요 버튼에만 쓴다. 본문 글자나 넓은 바탕에 쓰지 않는다. 링크 색(`link`)과 섞지 않는다.
  - 버튼·입력칸은 8px 사각형(`rounded-control`)이고 알약이 아니다. 카드·모달은 12px(`rounded-card`)에 1px `line` 테두리, 그림자 없음. 알약(`rounded-full`)은 탭(`Segmented`)·날짜 고르기·진행 막대에만 쓴다.
  - 탭은 pill-tab이다: 고른 것은 검정 바탕 흰 글자, 나머지는 테두리만.
  - 근무 데이터는 card-tint 색으로 구분한다. 오픈=노랑, 미들=민트, 마감=스카이, 직원=라벤더. 틴트 바탕(`*-bg`)에 같은 계열 진한 글자를 쓴다. 미정은 점선, 연차는 회색, 오류는 로즈 바탕 빨강, 경고는 피치 바탕 주황갈색이다.
  - 강조 배너는 진한 노랑(`bg-banner`), AI가 쓴 글은 연노랑 카드(`bg-open-bg`)다.
  - 통계는 surface색 띠(`StatStrip`, 테두리 없음)로 보여준다. 답이 되는 수치 하나만 `text-display`다.
  - 글꼴은 Inter + Noto Sans KR(한글). 제목은 600(`font-semibold`), 버튼은 500, 본문은 400. `font-bold`는 쓰지 않는다.
  - 화면 틀: surface색 사이드바(오른쪽 1px 선) 옆에 흰 본문. 로그인·가입은 네이비 히어로(`bg-navy`) 위에 흰 카드(`shadow-mockup`)와 장식 색 점.
  - 1024px 미만에서는 사이드바 대신 위에 매장 띠, 아래에 고정 탭(`components/Layout.tsx`)을 쓴다. 본문은 탭에 가리지 않게 아래를 띄운다.
  - 글자 크기·둥글기·그림자는 `@theme` 토큰을 쓴다: `text-micro`(11)·`text-caption`(13)·`text-title`(28)·`text-display`(36), `rounded-control`(8)·`rounded-card`(12), `shadow-modal`·`shadow-mockup`. `text-[13px]` 같은 임의 값을 새로 쓰지 않는다.
  - 입력칸 기본 높이는 44px(`inputClass`). 표 안의 촘촘한 칸은 `inputBase`에 높이를 따로 준다.
- 공통 UI: `components/ui.tsx`, 아이콘·마크: `components/Icon.tsx`(lucide 경로를 코드에 직접 넣음, 의존성 없음).
- Tailwind 주의: `w-full`이 다른 너비 클래스를 이긴다. 너비·높이를 따로 줄 때는 `inputBase`(w-full·높이 없음)를 쓴다.

## 알려진 단순화 (`shortcut:` 주석)
- 공휴일은 2026년만 하드코딩돼 있다(`lib/time.ts`).
- 익일 마감은 영업시간만 된다. 파트·직원 고정 근무 시각은 24:00까지만 고른다. 백엔드도 `26:00` 표기를 그대로 받는다(`util/TimeCodec`).
- 상시 근로자 수를 등록 구성원 수로 본다. 법 기준은 직전 1개월 평균 인원이다(`lib/rules.ts` `sizeOf`).
- 생성 진행률은 실제 진행이 아니라 시간 기반 추정이다(`Generate.tsx`).
- `web/README.md`는 예전 내용이 남아 있어 최신이 아니다.

## 작업 방식
- git: 보통 기능 브랜치(`feat/...`)에서 커밋·푸시한다. 머지를 요청받으면 `gh pr create`로 PR을 올리고 `gh pr merge --rebase --delete-branch`로 머지한다. main에 직접 머지하거나 푸시하지 않는다. PR을 만든 직후에는 GitHub가 머지 가능 여부를 아직 계산하지 못해 `gh pr merge`가 실패할 수 있으니 몇 초 뒤 다시 시도한다.
- "커밋푸시해"는 기능 브랜치에 커밋·푸시까지, "머지해"는 PR 생성과 머지까지 한다. 머지 뒤 로컬은 main으로 돌아온다. 커밋 메시지는 한국어이고, 끝에 `Co-Authored-By` 줄을 붙인다.
- 커밋 전에 `.env*`가 포함되지 않았는지, 키 문자열이 없는지 확인한다.
- 화면 확인: 이 기기에는 Chrome이 없지만 Docker는 있다. `npx vite --port 5199`를 띄우고 `mcr.microsoft.com/playwright` 이미지(`--network host`)에서 Playwright 스크립트로 스크린샷을 찍는다. `/api/`로 시작하는 요청만 가로채 `src/lib/__tests__/fixtures.ts` 데이터로 응답하고(`**/api/**` 패턴은 `src/api/*.ts` 모듈까지 막는다), localStorage `autoschedule-session`에 사용자를 넣으면 로그인 없이 화면이 뜬다. 실제 백엔드를 거친 동작은 이 방법으로 확인되지 않는다.
