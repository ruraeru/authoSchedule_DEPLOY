# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

autoschedule is a Spring Boot 4.1.1 web app (Java 17 toolchain, Gradle, group `com.example`). All code lives under `com.example.autoschedule` (entry point `AutoscheduleApplication`): `auth/` (email login, JWT), `controller`/`service`/`repository`/`entity`/`dto`, `ai/` (AI schedule generation; the default generator is the rule-based `service/RuleScheduleGenerator`). Tables: `users`, `stores`, `store_hours`, `store_demand`, `parts`, `workers`, `worker_availability`, `templates`, `schedules`, `shifts`, `schedule_changes`. They are created by Hibernate from the entities; there is no SQL schema file.

The frontend is the sibling folder `../autoSchedule_FE` (React, `web/`). Its vite dev server proxies `/api` to localhost:8080, so cookies are same-origin.

Stack: Spring Data JPA (Hibernate) + Spring Web MVC (`spring-boot-starter-webmvc`) + MySQL (`mysql-connector-j`) + Lombok (annotation processor is configured for both main and test).

## Commands

Use the Gradle wrapper (on Windows PowerShell: `.\gradlew.bat`):

- Run app: `.\gradlew.bat bootRun`
- Build: `.\gradlew.bat build`
- All tests: `.\gradlew.bat test`
- Single test class: `.\gradlew.bat test --tests "com.example.autoschedule.service.ShiftValidatorTest"`
- Single test method: `.\gradlew.bat test --tests "com.example.autoschedule.service.ShiftValidatorTest.methodName"`

No lint/formatter is configured.

On Linux/macOS use `./gradlew`. `settings.gradle` applies the foojay toolchain resolver, so Gradle downloads JDK 17 if it is not installed.

Docker: all settings live in one `.env` at the repository root (`cp ../.env.example ../.env`, fill in `DB_ROOT_PASSWORD`, `DB_PASSWORD` and `JWT_SECRET`). Run `docker compose up -d --build` from the root, or `docker compose --env-file ../.env up -d --build` here for the backend alone. The stack is MySQL 8.4 (volume `db-data`; the app connects as user `autoschedule`, created only when the volume is empty) plus the app on host port `APP_PORT` (default 8082; 8080 inside the container). To run the frontend too, use `../docker-compose.yml` (next to both repos): it includes this compose file and adds the `web` service (nginx on port `WEB_PORT`, default 3002, proxying `/api` to `app:8080`).

## Runtime configuration

`src/main/resources/application.properties` points at a local MySQL: `jdbc:mysql://localhost:3306/autoschedule` (timezone `Asia/Seoul`, user `root`). A MySQL instance with an `autoschedule` database must be running, otherwise the app and the `@SpringBootTest` context-load test fail at startup (the test has no DB override or embedded DB).

Schema changes are Flyway scripts in `src/main/resources/db/migration` (`V1__baseline.sql` is the production schema of 2026-12-09; a database older than Flyway is baselined at version 1). `spring.jpa.hibernate.ddl-auto=validate`: the app refuses to start when an entity and its table differ, so every entity change that touches a column, index or table needs a new `V{n}__name.sql` in the same commit. Never edit a script that has already run. SQL logging (`show-sql`, `format_sql`, bound values at TRACE) is only on in the `dev` profile (`application-dev.properties`, enable with `SPRING_PROFILES_ACTIVE=dev`), because bound values include password and token hashes.

### Local DB setup

The project was renamed from MoneyBug to autoschedule, and the DB from `moneybug` to `autoschedule`. DB contents are not in git; the Flyway scripts are the source of truth for the schema. On a fresh machine, create the DB once, and Flyway creates the tables on first start:

`CREATE DATABASE IF NOT EXISTS autoschedule DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;`

Data in the old `moneybug` DB is not migrated automatically. To carry an account over without its stores/staff, copy just the `users` row (the table is `users`, keyed by `email`):

`CREATE TABLE IF NOT EXISTS autoschedule.users LIKE moneybug.users; INSERT INTO autoschedule.users SELECT * FROM moneybug.users WHERE email LIKE 'demo2%';`

The default password in `application.properties` (`1234`) is a placeholder; the real root password is passed via `SPRING_DATASOURCE_PASSWORD`. The start script `~/run-moneybug.ps1` (name unchanged) prompts for that password and an optional Gemini key, sets `JWT_SECRET`, then runs `.\gradlew.bat bootRun`. Run it in its own PowerShell window. Built jars are now named `autoschedule-0.0.1-SNAPSHOT.jar`.

## Auth architecture

Email + password login. `POST /api/auth/signup` and `/login` return `{id, name, email}` and set two HttpOnly cookies (`SameSite=Lax`): `access_token` (JWT, `jwt.access-ttl-seconds`) and `refresh_token` (opaque, only its SHA-256 is stored in `RefreshToken`, rotated on `POST /api/auth/refresh`). `POST /api/auth/logout` revokes the refresh token and clears both cookies. Signup logs the user in immediately.
- `auth/jwt/JwtAuthenticationFilter` reads the JWT from the `access_token` cookie, or from an `Authorization: Bearer` header (for curl/API tools), and sets the user id (`Long`) as the principal. Controllers take it with `@AuthenticationPrincipal Long userId`.
- Passwords are stored as BCrypt hashes (`users.password_hash`). Auth failures are `AuthException` (401); everything else uses `ApiException`.
- Error bodies are plain Korean text (the frontend shows `res.text()` as-is), see `exception/ApiExceptionHandler` and `ValidationExceptionHandler`.

Required env vars: `JWT_SECRET` (>= 32 bytes; the app won't start without it) and `SPRING_DATASOURCE_PASSWORD` if your MySQL password is not the one in `application.properties`. Optional: `COOKIE_SECURE=true` behind HTTPS, AI settings (next section), `CORS_ALLOWED_ORIGINS` (comma separated) when the frontend runs on another origin of the same site (cookies are `SameSite=Lax`). `GET /actuator/health` is public (status only) and is used by the compose healthcheck. `@SpringBootTest` tests need `JWT_SECRET` too. jjwt uses the `orgjson` serializer on purpose (Boot 4 ships Jackson 3).

## Schedule generation

`POST /api/schedules/generate` takes `{periodStart, weeklyHolidayPay: MINIMIZE|ALLOW, priority: FAIRNESS|COST, fillContractHours, engine: "RULE"|"AI"}` (`engine` default `RULE`, unknown value = 400 `생성 방식 값이 올바르지 않습니다. (RULE | AI)`). Both engines load the same `AiContext` (`AiScheduleService.loadContext`), replace the month's DRAFT (CONFIRMED untouched), save with `generation_type=AI` (a DB ENUM: never add constants to DB-mapped enums, there is no migration tool) and set the new nullable column `schedules.engine` (`RULE`|`AI`, null on old rows, returned as `engine`). Manual and template schedules leave `engine` null.
- `RULE` (default): `service/RuleScheduleGenerator`, pure and deterministic, milliseconds. A part-timer's `availableParts` means "may work this part on this weekday". For every date and part it places `required` people (weekday demand rows that cover the part time range, max; none cover = max of overlapping rows; store has no demand = 1). Full-time staff are placed on their fixed weekday hours (not counted toward `required`); full-time staff with no fixed hours are not placed and are named in the summary. Never on day-off dates or outside store hours; no overlaps; adults max 8 h/day and 40 h/week (and the worker's preferred max weekly hours), minors 22:00 end, 7 h/day, 35 h/week; breaks from `BreakCalculator`. MINIMIZE prefers people who stay under 15 h that week, then people already at or over it, then people it pushes over; a slot is never left empty for that. FAIRNESS = fewest hours this month; COST = lowest wage then fewest hours; ties by worker id. Unfilled slots stay empty and are counted. The one-line Korean summary goes in `aiComment` ("자동 생성: 근무 96건 배치, 인원 부족 3건(1/5 마감, ...)"). Hours worked in the previous month's part of the first week are unknown to it. An empty result is 422.
- `AI`: `ai/AiSchedulePipeline` (prompt, validation, one correction round) through a `ScheduleAiClient`, behind `AiGenerationLimiter`, picked by `AI_PROVIDER`:
  - `ollama` (default): `ai/OllamaClient` calls an Ollama-compatible `/api/chat` at `LLM_BASE_URL` (default `https://ai.ruraeru.xyz`) with model `LLM_MODEL` (default `qwen3.5:9b`) and `Authorization: Bearer LLM_API_KEY`. Request options: `think:false`, `stream:false` (one JSON response; nothing is sent until generation ends, so a proxy in front of the LLM server must allow a long idle read), `options.num_ctx`, `keep_alive:"30m"`. It converts the Gemini-style response schema (`AiPromptBuilder.responseSchema()`) to JSON Schema for `format`. `LLM_NUM_CTX` (default 8192), `LLM_TIMEOUT_SECONDS` (default 300). One run with qwen 9b took about 3.5 minutes.
  - `gemini`: `ai/GeminiClient`, needs `GEMINI_API_KEY`.

## Legal constants and labor cost numbers

`service/LaborRules` is the one dated table (`LaborRules.on(date)` / `forMonth(month)`): minimum wage (10,320 for 2026, 10,700 from 2027-01-01), weekly-holiday-pay threshold 15 h, premium rate 50%, night window 22:00-06:00, standard 8 h/day and 40 h/week, minors 7 h/day and 35 h/week. `LaborCostCalculator`, `ShiftValidator`, the generator and the default store minimum wage (`StoreService`, today's date) read it; add a row with its effective date when the law changes. `BreakCalculator` thresholds (4 h/8 h) and the 52 h cap in `StaffService` are still literals.

The server is the only place that computes money. `ReportService.compute` (LaborCostCalculator, a Mon-Sun week belongs to the month of its Monday, neighbor-month shifts included for weeks that straddle months) feeds three things: `GET /schedules/{id}/report`, the `totals` object in every schedule response (`totalWorkHours, basePay, weeklyHolidayPay, overtimePremium, nightPremium, totalLaborCost, holidayPayTargetCount`), and the stored columns `total_work_hours` (rounded int), `expected_labor_cost`, `holiday_pay_target_count`, refreshed on every schedule write (`ScheduleService`, `TemplateService`, `AiScheduleService`) and on staff create/update/delete. The response `totals` is computed on every read, so it always equals the report; the stored columns can go stale only when a neighbor month or store size changes. The report also returns `minimumWage` (legal minimum for the month) and `belowMinimumWage` `[{workerId, name, hourlyWage}]`.

## Store / staff API (frontend shape)

`GET/PUT /api/stores/me` exchange the frontend `Store` as one object (hours, parts, demand included); `GET` creates a default store for a new user. `GET/POST /api/staff`, `PUT/DELETE /api/staff/{id}` exchange the frontend `Staff`. The service unpacks them into `stores`/`store_hours`/`parts`/`store_demand` and `workers`/`worker_availability`. Weekday arrays are 0=Mon..6=Sun.

Worker link (no account): `GET /api/stores/me` returns `shareCode` (created on first read; `POST /api/stores/me/share-code` rotates it). `/api/public/s/{code}/**` is open in `SecurityConfig`: `GET` lists staff names, `POST /login` takes `{staffId, pin}` (4 digits; the first login sets the PIN, BCrypt in `workers.pin_hash`; 5 wrong tries lock that worker for 15 minutes) and returns a worker token sent as `Authorization: Bearer`. The token subject is `w:{id}`, so `JwtProvider.parseUserId` rejects it on owner APIs, and it dies when the PIN changes (`DELETE /api/staff/{id}/pin`) or the code is rotated. `GET /me`, `PUT /me/availability` (part-timers: parts per weekday; everyone: days off from today on; sets `availability_submitted_at`), `GET /schedules` (CONFIRMED only, latest 3 months, no wages). See `WorkerPortalService`.

Account (`auth/AccountService`): signup requires `agreed: true` and stores `users.terms_agreed_at`. `PUT /api/account/password` and `POST /api/account/delete` re-check the current password and clear the cookies; delete removes the store, staff, schedules and templates. `POST /api/auth/password-reset` always answers 204 and mails a 30-minute single-use link (`password_reset_tokens` keeps only the SHA-256) to `${APP_PUBLIC_URL}/reset-password?token=`; `POST /api/auth/password-reset/confirm` sets the password and logs out every device. Mail needs `MAIL_HOST` (+ `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`); with it empty nothing is sent and a warning is logged.

Retiring staff: `POST /api/staff/{id}/retire` sets `workers.retired_at`, clears the PIN and removes that person's shifts dated after today from every schedule; past shifts and cost stay. Retired workers are left out of generation, prefill, template apply, the store-size count and the worker link (`findByStoreIdAndRetiredAtIsNullOrderById`); reports still load everyone. `POST /api/staff/{id}/restore` undoes it (removed shifts do not come back).
- Store size: `sizeMode` (`AUTO`|`UNDER_5`|`OVER_5`, column `size_mode`, null = AUTO) is the setting; `size` (column `scale`) is the applied value. AUTO means 5+ registered staff = `OVER_5` (same rule as the frontend `sizeOf`), recomputed on store save and on staff create/delete.
- Parts carry `required` (column `required_count`, null = 1). The frontend sends no `demand`; when it is missing, `store_demand` rows are derived from the parts (part time range, every day, `required`).
- Day-off requests: `Staff.daysOff` (`["2026-12-24", ...]`, missing = empty) is stored as an `@ElementCollection` on `Worker` (table `worker_days_off`). `prefillFixed`, AI generation (prompt lists the dates inside the month; `AiSchedulePipeline.check` rejects lines on them) and template apply (skipped with a warning) do not place shifts on those dates. Manual shift writes on those dates are rejected with 409 (in the PUT bulk save only new or moved shifts; untouched stored shifts pass).
- Deletes: the Hibernate FKs have no ON DELETE action, so the services clean up first. Deleting a part sets `shifts.part_id` to null and deletes its `worker_availability` rows; deleting a staff member deletes their shifts and leaves.
- `POST /api/templates/copy-previous-month` `{periodStart}` (`TemplateService.copyPreviousMonth`): takes the month before `periodStart` (confirmed schedule first, else draft), turns its first full Mon-Sun week into a template body (`toBody`, same rule as template save without `weekStart`) and runs the same month apply as `/templates/{id}/apply` (replaces that month's DRAFT, `generation_type=TEMPLATE`, skips retired staff, day-off dates and rule violations). No previous-month schedule = 404 `지난달(YYYY-MM) 근무표가 없습니다.`; empty first week = 400.
- Change notices: `PUT /api/schedules/{id}/shifts` (`ScheduleService.saveAll`) is the only write that accepts a CONFIRMED schedule (the single-shift endpoints and template apply stay DRAFT-only; a TENTATIVE shift in a confirmed save is 409). On a confirmed save it compares stored and incoming NORMAL shifts by worker, date, time and part (`ScheduleService.changes`) and adds one `schedule_changes` row per affected worker and shift (`V3__schedule_changes.sql`, entity `ScheduleChange`: `schedule_id`, `worker_id`, `changed_at`, `kind` varchar `ADDED`|`REMOVED`|`CHANGED`, `work_date`, `summary` like "1/5(화) 오픈 08:00–12:00 → 마감 17:00–22:00"); the response carries `changedWorkers` (0 otherwise). DRAFT saves and the first confirm write nothing. Rows go away with their schedule (cascade on `Schedule.changes`) and with their worker (`StaffService.delete` deletes them first). The worker link's `GET /schedules` returns `changes` `[{changedAt, kind, date, summary}]`: that worker's rows of the last 14 days, newest first, at most 30.
- `POST /api/schedules` with `prefillFixed` fills staff fixed hours and part-timer fixed parts (same as the frontend `fixedShifts`). `DELETE /api/schedules/{id}` deletes a schedule, confirmed or not. Schedule and template lists are empty (not 404) before the store exists.

Times: end times beyond 24:00 are sent as `26:00` (02:00 next day), see `util/TimeCodec`. The DB stores clock time (`02:00`); an end time that is earlier than or equal to the start means the next day. Part `tone` has no column, so it is derived from the start-time order. Schedule logic (`service/Minutes`, `dto/TimeText`) uses the same rule: shift ends past midnight are sent as `26:00`, stored as `02:00`, and handled as minutes >= 1440. `ShiftValidator` checks overlaps across days, and night premium counts the hours after midnight.

The comments in `application.properties` are Korean and appear mojibake'd (`?`) in the file; preserve the file's encoding when editing it.
