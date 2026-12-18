package com.example.autoschedule.service;

import com.example.autoschedule.ai.AiContext;
import com.example.autoschedule.ai.AiContext.*;
import com.example.autoschedule.ai.AiGenerationLimiter;
import com.example.autoschedule.ai.AiSchedulePipeline;
import com.example.autoschedule.ai.AiSchedulePipeline.AcceptedLine;
import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.dto.ScheduleDto.ShiftBody;
import com.example.autoschedule.dto.TimeText;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 근무표 자동 생성 (POST /schedules/generate). engine=RULE(기본)은 서버 규칙 생성기, engine=AI 는 LLM.
 * 1) 입력 수집(짧은 읽기 트랜잭션) → 2) 생성: RULE 은 즉시 계산, AI 는 호출·검증·보정(트랜잭션 밖) → 3) DRAFT 로 저장(짧은 쓰기 트랜잭션).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiScheduleService {

    private static final Pattern STAFF_REF = Pattern.compile("#(\\d+)");

    public static final String NONE = "NONE";
    public static final String RUNNING = "RUNNING";
    public static final String DONE = "DONE";
    public static final String FAILED = "FAILED";

    /** 사장님 화면이 보는 AI 생성 상태. state 가 NONE 이면 나머지는 비어 있다. */
    public record Generation(String state, String periodStart, long elapsedSeconds, String error, Long scheduleId) {}

    private record Job(String state, String periodStart, Instant startedAt, String error, Long scheduleId) {
        Generation view() {
            return new Generation(state, periodStart, Duration.between(startedAt, Instant.now()).toSeconds(), error, scheduleId);
        }
    }

    // shortcut: 메모리에만 둔다. 재시작하면 돌던 생성과 그 상태가 함께 사라진다(화면에서는 표시가 없어진다), 서버를 여러 대로 늘릴 때 DB로 옮긴다
    private final Map<Long, Job> jobs = new ConcurrentHashMap<>(); // 매장 id → 마지막 AI 생성
    // 동시에 도는 수는 AiGenerationLimiter 가 막으므로 스레드 수 제한은 따로 두지 않는다
    private final ExecutorService background = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "ai-generation");
        t.setDaemon(true);
        return t;
    });

    private final CurrentStore currentStore;
    private final WorkerRepository workerRepository;
    private final PartRepository partRepository;
    private final WorkerAvailabilityRepository availabilityRepository;
    private final ScheduleRepository scheduleRepository;
    private final AiSchedulePipeline pipeline;
    private final AiGenerationLimiter limiter;
    private final PlatformTransactionManager transactionManager;
    private final ReportService reportService;

    /** 규칙 기반 생성: 바로 계산해 저장한 근무표를 돌려준다. */
    public ScheduleDto.Response generate(Long userId, ScheduleDto.GenerateRequest req) {
        AiContext ctx = context(userId, req);
        RuleScheduleGenerator.Result result = RuleScheduleGenerator.generate(ctx);
        if (result.lines().isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "배치할 수 있는 근무가 없습니다. 알바생의 가능 파트와 영업시간, 필요 인원을 확인하세요.");
        }
        return new TransactionTemplate(transactionManager)
                .execute(status -> save(userId, ctx, result.lines(), workers -> result.summary(), ScheduleDto.ENGINE_RULE));
    }

    /**
     * AI 생성: 몇 분 걸리므로 요청은 바로 돌려보내고 다른 스레드에서 만든다. 입력 오류와 한도 거절(409·429·503)은 여기서 바로 던진다.
     * 결과는 {@link #generation}으로 본다. 끝나면 그 달의 DRAFT 를 새 근무표로 바꾼다(만드는 동안 고친 DRAFT 도 바뀐다).
     */
    public Generation start(Long userId, ScheduleDto.GenerateRequest req) {
        AiContext ctx = context(userId, req);
        long storeId = ctx.storeId();
        limiter.acquire(userId, storeId);
        Job job = new Job(RUNNING, ctx.month().atDay(1).toString(), Instant.now(), null, null);
        jobs.put(storeId, job);
        try {
            background.execute(() -> run(userId, ctx, job));
        } catch (RuntimeException e) {
            jobs.remove(storeId);
            limiter.release(storeId);
            throw e;
        }
        return job.view();
    }

    private void run(Long userId, AiContext ctx, Job job) {
        String error = "근무표를 만들지 못했습니다. 잠시 후 다시 시도해 주세요.";
        Long scheduleId = null;
        try {
            // 읽기 트랜잭션은 끝났고 저장 트랜잭션은 아직 시작 전이라, 오래 걸리는 호출 동안 DB 락을 쥐지 않는다
            AiSchedulePipeline.Result result = pipeline.run(ctx);
            if (result.lines().isEmpty()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "AI가 조건에 맞는 근무를 만들지 못했습니다. 조건을 확인하고 다시 시도하세요.");
            }
            scheduleId = new TransactionTemplate(transactionManager).execute(status ->
                    save(userId, ctx, result.lines(), workers -> buildComment(result, workers), ScheduleDto.ENGINE_AI)).getId();
        } catch (ApiException e) {
            error = e.getMessage(); // 사용자에게 보일 문장으로 만든 예외다
        } catch (RuntimeException e) {
            log.error("AI generation failed: storeId={}", ctx.storeId(), e);
        } finally {
            // 상태를 먼저 바꾸고 자리를 놓는다: 반대로 하면 바로 이어 시작한 새 생성의 상태를 덮을 수 있다
            jobs.put(ctx.storeId(), new Job(scheduleId == null ? FAILED : DONE, job.periodStart(), job.startedAt(),
                    scheduleId == null ? error : null, scheduleId));
            limiter.release(ctx.storeId());
        }
    }

    /** 지금 매장의 마지막 AI 생성 상태. 없으면 NONE. */
    public Generation generation(Long userId) {
        return currentStore.find(userId).map(s -> jobs.get(s.getId())).map(Job::view)
                .orElse(new Generation(NONE, null, 0, null, null));
    }

    /** 끝난(완료·실패) 생성의 알림을 지운다. 도는 중이면 그대로 둔다. */
    public void dismiss(Long userId) {
        currentStore.find(userId).ifPresent(s -> jobs.computeIfPresent(s.getId(), (id, j) -> RUNNING.equals(j.state()) ? j : null));
    }

    private AiContext context(Long userId, ScheduleDto.GenerateRequest req) {
        TransactionTemplate readTx = new TransactionTemplate(transactionManager);
        readTx.setReadOnly(true);
        return readTx.execute(status -> loadContext(userId, req));
    }

    // ---------------------------------------------------------------- 1단계: 입력 수집

    private AiContext loadContext(Long userId, ScheduleDto.GenerateRequest req) {
        Store store = currentStore.find(userId)
                .orElseThrow(() -> ApiException.notFound("매장 정보를 찾을 수 없습니다."));
        List<Worker> workers = workerRepository.findByStoreIdAndRetiredAtIsNullOrderById(store.getId());
        if (workers.isEmpty()) throw ApiException.badRequest("직원·알바생을 먼저 등록하세요");

        List<Long> workerIds = workers.stream().map(Worker::getId).toList();
        List<WorkerAvailability> rows = availabilityRepository.findByWorkerIdIn(workerIds);
        Map<Long, List<WorkerAvailability>> availability = rows.stream()
                .collect(Collectors.groupingBy(a -> a.getWorker().getId()));
        Map<Long, PartTables> tables = PartTables.of(rows, availabilityRepository.findMonthRowsByWorkerIdIn(workerIds));

        Map<Long, StaffInfo> staff = new LinkedHashMap<>();
        for (Worker w : workers) {
            PartTables own = w.isFullTime() ? PartTables.NONE : tables.getOrDefault(w.getId(), PartTables.NONE);
            Map<Weekday, int[]> fixedByDay = new EnumMap<>(Weekday.class);
            for (WorkerAvailability a : availability.getOrDefault(w.getId(), List.of())) {
                if (w.isFullTime() && a.getStartTime() != null && a.getEndTime() != null) {
                    fixedByDay.put(a.getDayOfWeek(), new int[]{Minutes.ofStart(a.getStartTime()),
                            Minutes.ofEnd(a.getStartTime(), a.getEndTime())});
                }
            }
            staff.put(w.getId(), new StaffInfo(w.getId(), w.getName(), w.isFullTime(), w.isMinor(), w.getHourlyWage(),
                    w.getTitle(), w.getContractWeeklyHours(), w.getMinWeeklyHours(), w.getMaxWeeklyHours(),
                    own.base(), fixedByDay, Set.copyOf(w.getDaysOff()), own.monthly()));
        }

        Map<Long, PartInfo> parts = new LinkedHashMap<>();
        for (Part p : partRepository.findByStoreIdOrderByStartTime(store.getId())) {
            parts.put(p.getId(), new PartInfo(p.getId(), p.getName(), Minutes.ofStart(p.getStartTime()),
                    Minutes.ofEnd(p.getStartTime(), p.getEndTime()), p.getBreakMinutes() == null ? 0 : p.getBreakMinutes()));
        }

        Map<Weekday, DayHours> hours = new EnumMap<>(Weekday.class);
        for (StoreHours h : store.getHours()) {
            hours.put(h.getDayOfWeek(), new DayHours(Minutes.ofStart(h.getOpenTime()),
                    Minutes.ofEnd(h.getOpenTime(), h.getCloseTime())));
        }
        List<DemandInfo> demand = store.getDemand().stream()
                .map(d -> new DemandInfo(d.getDayOfWeek(), Minutes.ofStart(d.getStartTime()),
                        Minutes.ofEnd(d.getStartTime(), d.getEndTime()), d.getRequiredCount()))
                .toList();

        return new AiContext(store.getId(), store.getScale(), YearMonth.from(req.getPeriodStart()), staff, parts, hours,
                demand, req.getWeeklyHolidayPay(), req.priorityEnum(), req.isFillContractHours());
    }

    // ---------------------------------------------------------------- 4단계: DRAFT 저장

    private ScheduleDto.Response save(Long userId, AiContext ctx, List<AcceptedLine> lines,
                                      Function<Map<Long, Worker>, String> comment, String engine) {
        // 요청 스레드가 아닐 수 있어서(AI) 헤더 대신 입력을 읽을 때 정한 매장 id 로 잠근다
        Store store = currentStore.findLockedById(ctx.storeId(), userId)
                .orElseThrow(() -> ApiException.notFound("매장 정보를 찾을 수 없습니다."));

        Map<Long, Worker> workers = workerRepository.findByStoreIdOrderById(store.getId()).stream()
                .collect(Collectors.toMap(Worker::getId, w -> w));
        Map<Long, Part> parts = partRepository.findByStoreIdOrderByStartTime(store.getId()).stream()
                .collect(Collectors.toMap(Part::getId, p -> p));

        // 같은 달 DRAFT 는 지우고 새로 만든다(CONFIRMED 유지)
        scheduleRepository.deleteAll(scheduleRepository.findByStoreIdAndTargetYearMonthAndStatus(
                store.getId(), ctx.month().toString(), Schedule.Status.DRAFT));
        scheduleRepository.flush();

        Schedule schedule = new Schedule();
        schedule.setStore(store);
        schedule.setTargetYearMonth(ctx.month().toString());
        schedule.setStatus(Schedule.Status.DRAFT);
        schedule.setGenerationType(Schedule.GenerationType.AI); // DB ENUM 이라 값을 늘리지 않는다. 방식은 engine 에 둔다
        schedule.setEngine(engine);
        schedule.setWeeklyHolidayPay(ctx.weeklyHolidayPay());
        schedule.setPriority(ctx.priority());
        schedule.setUpdatedAt(LocalDateTime.now());

        List<WorkBlock> blocks = new ArrayList<>();
        for (AcceptedLine l : lines) {
            Worker worker = workers.get(l.staffId());
            Part part = l.partId() == null ? null : parts.get(l.partId());
            if (worker == null || (l.partId() != null && part == null)) {
                throw ApiException.conflict("생성 중 구성원 또는 파트가 변경되었습니다. 다시 시도하세요.");
            }
            // 휴게시간·15분 단위·고용 형태 규칙은 수동 편집과 같은 정규화 경로를 쓴다.
            ShiftBody body = ShiftBody.builder()
                    .staffId(worker.getId())
                    .date(l.date().toString())
                    .start(TimeText.format(Minutes.toTime(l.startMin())))
                    .end(TimeText.formatEnd(Minutes.toTime(l.startMin()), Minutes.toTime(l.endMin())))
                    .partId(part == null ? null : String.valueOf(part.getId()))
                    .build();
            Shift shift = ScheduleService.normalize(body, worker, part);
            blocks.add(WorkBlock.of(shift));
            schedule.addShift(shift);
        }
        ShiftValidator.validate(blocks); // 최종 방어선

        reportService.refresh(store, schedule);
        schedule.setAiComment(comment.apply(workers));
        return reportService.toResponse(store, scheduleRepository.save(schedule));
    }

    /** notes 의 "#번호" 를 구성원 이름으로 복원하고, 서버가 아는 사실(제외 줄 수·미충원)을 덧붙인다. */
    private static String buildComment(AiSchedulePipeline.Result result, Map<Long, Worker> workers) {
        String notes = result.notes() == null ? "" : result.notes();
        Matcher m = STAFF_REF.matcher(notes);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            Worker w = workers.get(Long.valueOf(m.group(1)));
            m.appendReplacement(sb, Matcher.quoteReplacement(w == null ? m.group() : w.getName()));
        }
        m.appendTail(sb);

        if (result.unfilledCount() > 0) {
            sb.append(" 인력이 부족해 채우지 못한 시간대가 ").append(result.unfilledCount()).append("건 있습니다.");
        }
        if (result.removedCount() > 0) {
            sb.append(" AI 배치 중 규칙에 맞지 않은 ").append(result.removedCount()).append("건은 빼고 자동 배치로 보충했습니다.");
        }
        return sb.toString().trim();
    }
}