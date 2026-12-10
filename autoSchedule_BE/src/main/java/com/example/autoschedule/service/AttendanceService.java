package com.example.autoschedule.service;

import com.example.autoschedule.dto.AttendanceDto;
import com.example.autoschedule.dto.TimeText;
import com.example.autoschedule.entity.Attendance;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Shift;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Worker;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.AttendanceRepository;
import com.example.autoschedule.repository.ScheduleRepository;
import com.example.autoschedule.repository.ShiftRepository;
import com.example.autoschedule.repository.WorkerRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 출퇴근 기록. 알바생이 확정된 자기 근무에 출근·퇴근을 한 번씩 누르고, 사장님이 보고 고친다. 위치·기기 확인은 없다.
 * 기록은 근무를 사람·날짜·계획 시작 시각으로 가리킨다(근무 줄은 저장할 때 새로 쓰여 id 가 사라질 수 있다). 근무와 기록을 잇는 곳은
 * {@link #match} 하나다: 출근한 뒤 계획 시작이 옮겨진 근무도 그 기록을 그대로 쓴다. 근무표에서 그 근무가 없어져도
 * 기록은 지우지 않고 월별 목록에 "근무표에 없는 기록"으로 보여준다. 급여 계산(ReportService)에는 쓰지 않는다.
 * 상태·지각·실근무 분은 여기 한 곳에서 계산해 화면에 그대로 내려준다(초는 버리고 분 단위로 본다).
 */
@Service
@Transactional
public class AttendanceService {

    /** 출근은 계획 시작 이만큼 전부터 계획 종료까지 누를 수 있다(분) */
    static final int EARLY_MINUTES = 30;
    /** 퇴근은 계획 종료 뒤 이만큼까지 누를 수 있다(시간). 그 뒤에도 퇴근이 없으면 "퇴근 누락" */
    static final int CLOCK_OUT_HOURS = 6;
    /** 계획 시작보다 이 분을 넘겨 출근하면 지각 */
    static final int LATE_GRACE_MINUTES = 5;
    /** 사장님이 넣는 시각의 끝: 근무 날짜 다음 날 이 시각 */
    private static final LocalTime NEXT_DAY_LIMIT = LocalTime.of(6, 0);

    public static final String BEFORE = "BEFORE";
    public static final String WORKING = "WORKING";
    public static final String DONE = "DONE";
    public static final String NO_SHOW = "NO_SHOW";
    public static final String NO_CLOCK_OUT = "NO_CLOCK_OUT";
    public static final String ORPHAN = "ORPHAN";

    private final AttendanceRepository records;
    private final CurrentStore currentStore;
    private final ScheduleRepository scheduleRepository;
    private final ShiftRepository shiftRepository;
    private final WorkerRepository workerRepository;
    private final Clock clock;

    @Autowired
    public AttendanceService(AttendanceRepository records, CurrentStore currentStore, ScheduleRepository scheduleRepository,
                             ShiftRepository shiftRepository, WorkerRepository workerRepository) {
        // 다른 서비스의 LocalDateTime.now() 와 같은 시계(JVM 기본 시간대)
        this(records, currentStore, scheduleRepository, shiftRepository, workerRepository, Clock.systemDefaultZone());
    }

    /** 테스트용: 시계를 고정한다 */
    AttendanceService(AttendanceRepository records, CurrentStore currentStore, ScheduleRepository scheduleRepository,
                      ShiftRepository shiftRepository, WorkerRepository workerRepository, Clock clock) {
        this.records = records;
        this.currentStore = currentStore;
        this.scheduleRepository = scheduleRepository;
        this.shiftRepository = shiftRepository;
        this.workerRepository = workerRepository;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 알바생

    /** 출근: 계획 시작 30분 전부터 계획 종료까지. 이미 눌렀으면 그 기록을 그대로 돌려준다(되돌리기 없음). */
    public AttendanceDto.Mine clockIn(Worker worker, String shiftId) {
        Shift shift = ownShift(worker, shiftId);
        Attendance a = find(shift);
        if (a != null && a.getClockIn() != null) return mine(shift, a);
        LocalDateTime now = now();
        if (now.isBefore(startOf(shift).minusMinutes(EARLY_MINUTES))) {
            throw ApiException.badRequest("출근은 근무 시작 " + EARLY_MINUTES + "분 전부터 누를 수 있습니다.");
        }
        if (now.isAfter(endOf(shift))) {
            throw ApiException.badRequest("근무 시간이 지나 출근을 기록할 수 없습니다. 사장님께 알려 주세요.");
        }
        if (a == null) a = blank(worker.getStore().getId(), shift, now);
        a.setClockIn(now);
        // 동시에 두 번 누르면 유니크 키에 걸린 쪽이 예외로 롤백되고, 컨트롤러가 한 번 더 불러 위의 "이미 눌렀으면"으로 끝난다
        return mine(shift, records.save(a));
    }

    /** 퇴근: 출근한 뒤, 계획 종료 6시간 뒤까지. 이미 눌렀으면 그 기록을 그대로 돌려준다. */
    public AttendanceDto.Mine clockOut(Worker worker, String shiftId) {
        Shift shift = ownShift(worker, shiftId);
        Attendance a = find(shift);
        if (a == null || a.getClockIn() == null) throw ApiException.badRequest("출근을 먼저 눌러 주세요.");
        if (a.getClockOut() != null) return mine(shift, a);
        LocalDateTime now = now();
        if (now.isAfter(endOf(shift).plusHours(CLOCK_OUT_HOURS))) {
            throw ApiException.badRequest("퇴근을 기록할 수 있는 시간이 지났습니다. 사장님께 알려 주세요.");
        }
        if (!now.isAfter(a.getClockIn())) throw ApiException.badRequest("퇴근은 출근보다 뒤여야 합니다.");
        attach(a, shift);
        a.setClockOut(now);
        return mine(shift, records.save(a));
    }

    /** 이미 퇴근까지 기록된 근무인가(끝난 근무에는 대타 요청을 받지 않는다). */
    @Transactional(readOnly = true)
    public boolean clockedOut(Shift shift) {
        Attendance a = find(shift);
        return a != null && a.getClockOut() != null;
    }

    /**
     * 알바생 화면에 버튼·기록을 붙일 근무: 오늘 근무 전부와, 어제·내일 근무 중 지금 누를 수 있는 것
     * (자정을 넘겨 끝났거나 아직 퇴근을 안 누른 어제 근무, 자정 직후 시작이라 지금 출근할 수 있는 내일 근무).
     */
    @Transactional(readOnly = true)
    public List<AttendanceDto.Mine> mine(Worker worker) {
        LocalDateTime now = now();
        LocalDate today = now.toLocalDate();
        List<Shift> shifts = shiftRepository.findByWorkerIdAndWorkDateBetween(worker.getId(), today.minusDays(1), today.plusDays(1)).stream()
                .filter(AttendanceService::countable)
                .sorted(ORDER)
                .toList();
        Map<String, Attendance> matched = match(shifts, records.findByWorkerIdAndWorkDateBetween(worker.getId(), today.minusDays(1), today.plusDays(1)));
        return shifts.stream()
                .filter(s -> s.getWorkDate().equals(today) || canAct(s, matched.get(s.getId()), now))
                .map(s -> mine(s, matched.get(s.getId())))
                .toList();
    }

    // ---------------------------------------------------------------- 사장님

    /**
     * 대시보드: 오늘 날짜의 확정 근무와 그 기록, 그리고 어제 근무 중 아직 "근무 중"인 것(자정을 넘긴 마감 근무).
     * 1일에는 어제가 지난달 확정본에 있다. 근무표에 없는 기록은 월별 목록에서만 보여준다.
     */
    @Transactional(readOnly = true)
    public List<AttendanceDto.Row> today(Long userId) {
        Store store = currentStore.find(userId).orElse(null);
        if (store == null) return List.of(); // 가입 직후
        LocalDateTime now = now();
        LocalDate today = now.toLocalDate();
        LocalDate yesterday = today.minusDays(1);
        List<Shift> planned = Stream.of(yesterday, today).map(d -> YearMonth.from(d).toString()).distinct()
                .flatMap(m -> scheduleRepository.findByStoreIdAndTargetYearMonthAndStatus(store.getId(), m, Schedule.Status.CONFIRMED).stream())
                .flatMap(s -> s.getShifts().stream())
                .filter(s -> countable(s) && !s.getWorkDate().isBefore(yesterday) && !s.getWorkDate().isAfter(today))
                .toList();
        if (planned.isEmpty()) return List.of();
        return rows(planned, records.findByStoreIdAndWorkDateBetween(store.getId(), yesterday, today), Map.of(), now).stream()
                .filter(r -> r.date().equals(today.toString()) || WORKING.equals(r.status()))
                .toList();
    }

    /** 월별 목록: 그 근무표의 오늘까지 근무마다 한 줄, 그 달의 근무표에 없는 기록, 사람별 합계. */
    @Transactional(readOnly = true)
    public AttendanceDto.Month month(Long userId, Long scheduleId) {
        Store store = myStore(userId);
        Schedule schedule = scheduleRepository.findByIdAndStoreId(scheduleId, store.getId())
                .orElseThrow(() -> ApiException.notFound("근무표를 찾을 수 없습니다."));
        if (schedule.getStatus() != Schedule.Status.CONFIRMED) {
            throw ApiException.conflict("확정된 근무표만 출퇴근 기록을 볼 수 있습니다.");
        }
        LocalDateTime now = now();
        YearMonth month = YearMonth.parse(schedule.getTargetYearMonth());
        List<Shift> planned = schedule.getShifts().stream()
                .filter(s -> countable(s) && !s.getWorkDate().isAfter(now.toLocalDate()))
                .toList();
        // 지운 구성원의 기록은 함께 지워지므로 이름은 항상 있다(퇴사자 포함)
        Map<Long, String> names = workerRepository.findByStoreIdOrderById(store.getId()).stream()
                .collect(Collectors.toMap(Worker::getId, Worker::getName));
        List<AttendanceDto.Row> rows = rows(planned,
                records.findByStoreIdAndWorkDateBetween(store.getId(), month.atDay(1), month.atEndOfMonth()), names, now);
        return new AttendanceDto.Month(schedule.getTargetYearMonth(), rows, totals(rows));
    }

    /**
     * 사장님이 시각을 넣거나 고친다. 기록이 없던 근무(미출근 줄)에는 새로 만든다.
     * 출근은 근무 날짜의 그 시각이고, 다음 날 06:00 이전이면서 계획 시작에 더 가까우면 다음 날 시각으로 본다(밤 근무의 자정 뒤 출근).
     * 퇴근은 출근 뒤 처음 오는 그 시각이고 다음 날 06:00 을 넘을 수 없다.
     */
    public AttendanceDto.Row save(Long userId, AttendanceDto.SaveRequest req) {
        Store store = myStore(userId);
        Worker worker = workerRepository.findByIdAndStoreId(req.staffId(), store.getId())
                .orElseThrow(() -> ApiException.notFound("구성원을 찾을 수 없습니다."));
        LocalDateTime now = now();
        LocalDate date = req.date();
        LocalTime start = LocalTime.parse(req.start());
        if (date.isAfter(now.toLocalDate())) throw ApiException.badRequest("아직 오지 않은 근무입니다.");
        List<Shift> day = shiftRepository.findByWorkerIdAndWorkDateBetween(worker.getId(), date, date).stream()
                .filter(AttendanceService::countable).toList();
        Map<String, Attendance> matched = match(day, records.findByWorkerIdAndWorkDateBetween(worker.getId(), date, date));
        Shift shift = day.stream().filter(s -> s.getStartTime().equals(start)).findFirst().orElse(null);
        Attendance a = shift != null ? matched.get(shift.getId())
                : records.findByWorkerIdAndWorkDateAndPlannedStart(worker.getId(), date, start).orElse(null);
        if (a == null) {
            if (shift == null) throw ApiException.notFound("근무를 찾을 수 없습니다.");
            a = blank(store.getId(), shift, now);
        } else if (shift == null) {
            // 옛 계획 시작으로 가리킨 기록이 옮겨진 근무에 붙어 있으면 그 근무의 줄로 고친다(목록과 같게)
            Attendance found = a;
            shift = day.stream().filter(s -> matched.get(s.getId()) == found).findFirst().orElse(null);
        }

        LocalDateTime limit = date.plusDays(1).atTime(NEXT_DAY_LIMIT);
        LocalTime inTime = LocalTime.parse(req.clockIn());
        LocalDateTime in;
        if (a.getClockIn() != null && minute(a.getClockIn()).toLocalTime().equals(inTime)) {
            in = a.getClockIn(); // 안 고친 출근 시각은 그대로 둔다
        } else {
            LocalDateTime planned = date.atTime(shift != null ? shift.getStartTime() : start);
            LocalDateTime same = date.atTime(inTime);
            LocalDateTime next = same.plusDays(1);
            in = !next.isAfter(limit) && Duration.between(planned, next).abs().compareTo(Duration.between(planned, same).abs()) < 0 ? next : same;
        }
        LocalDateTime out = null;
        if (req.clockOut() != null && !req.clockOut().isBlank()) {
            out = minute(in).toLocalDate().atTime(LocalTime.parse(req.clockOut()));
            if (!out.isAfter(minute(in))) out = out.plusDays(1);
            if (out.isAfter(limit)) throw ApiException.badRequest("퇴근은 출근보다 뒤이고 다음 날 06:00 이전이어야 합니다.");
        }
        if (in.isAfter(now) || (out != null && out.isAfter(now))) throw ApiException.badRequest("아직 오지 않은 시각은 기록할 수 없습니다.");
        if (shift != null) attach(a, shift);
        a.setClockIn(in);
        a.setClockOut(out);
        a.setEditedByOwner(true);
        a = records.save(a);
        return shift != null ? row(shift, a, now) : orphan(a, worker.getName());
    }

    /** 기록을 지운다. 그 근무는 다시 "출근 전" 또는 "미출근"이 된다. */
    public void delete(Long userId, Long id) {
        records.delete(records.findByIdAndStoreId(id, myStore(userId).getId())
                .orElseThrow(() -> ApiException.notFound("기록을 찾을 수 없습니다.")));
    }

    // ---------------------------------------------------------------- 내부

    private static final Comparator<Shift> ORDER = Comparator.comparing(Shift::getWorkDate).thenComparing(Shift::getStartTime);

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** 확정된 근무표의 시각이 있는 일반 근무만 기록 대상이다(작성 중인 표, 미정·연차 제외). */
    private static boolean countable(Shift s) {
        return s.getStatus() == Shift.Status.NORMAL && s.getStartTime() != null && s.getEndTime() != null
                && s.getSchedule().getStatus() == Schedule.Status.CONFIRMED;
    }

    /** 남의 근무·작성 중인 표의 근무도 "없는 근무"로 답한다(대타 요청과 같다). */
    private Shift ownShift(Worker worker, String shiftId) {
        return shiftRepository.findById(shiftId)
                .filter(s -> s.getWorker().getId().equals(worker.getId()) && countable(s))
                .orElseThrow(() -> ApiException.notFound("근무를 찾을 수 없습니다."));
    }

    private Attendance find(Shift s) {
        Long workerId = s.getWorker().getId();
        LocalDate date = s.getWorkDate();
        List<Shift> day = shiftRepository.findByWorkerIdAndWorkDateBetween(workerId, date, date).stream()
                .filter(AttendanceService::countable).toList();
        return match(day, records.findByWorkerIdAndWorkDateBetween(workerId, date, date)).get(s.getId());
    }

    /**
     * 근무와 기록을 잇는 단 한 곳(근무 id → 기록). 먼저 사람·날짜·계획 시작이 같은 기록이다. 그런 기록이 없는 근무는,
     * 그 사람·그 날짜에 짝 없는 기록이 정확히 하나이고 짝 없는 근무도 이것 하나뿐일 때 그 기록을 쓴다
     * (출근한 뒤 사장님이 시작 시각을 옮긴 근무). 둘 이상이면 어느 것인지 알 수 없어 잇지 않는다.
     * shifts 에는 그 사람·그 날짜의 기록 대상 근무가 빠짐없이 있어야 한다. 저장된 계획 시각은 여기서 고치지 않는다(쓸 때 attach).
     */
    static Map<String, Attendance> match(Collection<Shift> shifts, Collection<Attendance> stored) {
        Map<String, Attendance> byKey = byKey(stored);
        Map<String, Attendance> out = new HashMap<>();
        Map<String, List<Shift>> loose = new LinkedHashMap<>(); // 사람|날짜 → 기록 없는 근무
        for (Shift s : shifts) {
            Attendance a = byKey.remove(key(s));
            if (a != null) out.put(s.getId(), a);
            else loose.computeIfAbsent(s.getWorker().getId() + "|" + s.getWorkDate(), k -> new ArrayList<>()).add(s);
        }
        Map<String, List<Attendance>> left = byKey.values().stream()
                .collect(Collectors.groupingBy(a -> a.getWorkerId() + "|" + a.getWorkDate()));
        loose.forEach((k, list) -> {
            List<Attendance> rest = left.get(k);
            if (list.size() == 1 && rest != null && rest.size() == 1 && overlaps(list.get(0), rest.get(0))) out.put(list.get(0).getId(), rest.get(0));
        });
        return out;
    }

    /** 옮겨진 근무는 예전 자리와 시간이 겹친다. 겹치지 않으면 지워진 근무의 기록이라 그날의 다른 근무에 붙이지 않는다. */
    private static boolean overlaps(Shift s, Attendance a) {
        LocalDateTime from = a.getWorkDate().atTime(a.getPlannedStart());
        LocalDateTime to = a.getWorkDate().atStartOfDay().plusMinutes(Minutes.ofEnd(a.getPlannedStart(), a.getPlannedEnd()));
        return from.isBefore(endOf(s)) && startOf(s).isBefore(to);
    }

    /** 기록을 쓸 때 계획 시각을 지금 근무에 맞춘다: 옮겨진 근무에 이어 붙인 기록의 키가 다시 맞는다(그 키는 비어 있다). */
    private static void attach(Attendance a, Shift s) {
        a.setPlannedStart(s.getStartTime());
        a.setPlannedEnd(s.getEndTime());
    }

    private static Attendance blank(Long storeId, Shift s, LocalDateTime now) {
        Attendance a = new Attendance();
        a.setStoreId(storeId);
        a.setWorkerId(s.getWorker().getId());
        a.setWorkDate(s.getWorkDate());
        a.setPlannedStart(s.getStartTime());
        a.setPlannedEnd(s.getEndTime());
        a.setCreatedAt(now);
        return a;
    }

    private static String key(Shift s) {
        return s.getWorker().getId() + "|" + s.getWorkDate() + "|" + s.getStartTime();
    }

    private static Map<String, Attendance> byKey(Collection<Attendance> list) {
        Map<String, Attendance> map = new LinkedHashMap<>();
        for (Attendance a : list) map.put(a.getWorkerId() + "|" + a.getWorkDate() + "|" + a.getPlannedStart(), a);
        return map;
    }

    private static LocalDateTime startOf(Shift s) {
        return s.getWorkDate().atTime(s.getStartTime());
    }

    /** 종료가 시작보다 이르거나 같으면 다음 날이다(Minutes 와 같은 규칙). */
    private static LocalDateTime endOf(Shift s) {
        return s.getWorkDate().atStartOfDay().plusMinutes(Minutes.ofEnd(s.getStartTime(), s.getEndTime()));
    }

    private static boolean canAct(Shift s, Attendance a, LocalDateTime now) {
        if (a == null || a.getClockIn() == null) {
            return !now.isBefore(startOf(s).minusMinutes(EARLY_MINUTES)) && !now.isAfter(endOf(s));
        }
        return a.getClockOut() == null && !now.isAfter(endOf(s).plusHours(CLOCK_OUT_HOURS));
    }

    private static LocalDateTime minute(LocalDateTime t) {
        return t.truncatedTo(ChronoUnit.MINUTES);
    }

    private static String hm(LocalDateTime t) {
        return t == null ? null : TimeText.format(t.toLocalTime());
    }

    private static Integer worked(Attendance a) {
        if (a == null || a.getClockIn() == null || a.getClockOut() == null) return null;
        return (int) Duration.between(minute(a.getClockIn()), minute(a.getClockOut())).toMinutes();
    }

    private static AttendanceDto.Mine mine(Shift s, Attendance a) {
        return new AttendanceDto.Mine(s.getId(), s.getWorkDate().toString(), a == null ? null : hm(a.getClockIn()),
                a == null ? null : hm(a.getClockOut()));
    }

    /** 계획된 근무 한 줄. 지각은 계획 시작보다 5분을 넘겨 출근한 분 수(넘지 않으면 0). */
    static AttendanceDto.Row row(Shift s, Attendance a, LocalDateTime now) {
        boolean in = a != null && a.getClockIn() != null;
        int late = in ? (int) Duration.between(startOf(s), minute(a.getClockIn())).toMinutes() : 0;
        if (late <= LATE_GRACE_MINUTES) late = 0;
        String status;
        if (!in) status = now.isAfter(endOf(s)) ? NO_SHOW : BEFORE;
        else if (a.getClockOut() != null) status = DONE;
        else status = now.isAfter(endOf(s).plusHours(CLOCK_OUT_HOURS)) ? NO_CLOCK_OUT : WORKING;
        String lateText = late > 0 ? "지각 " + late + "분" : null;
        String text = switch (status) {
            case BEFORE -> "출근 전";
            case NO_SHOW -> "미출근";
            case DONE -> lateText == null ? "정상" : lateText;
            case WORKING -> lateText == null ? "근무 중" : "근무 중 · " + lateText;
            default -> lateText == null ? "퇴근 누락" : "퇴근 누락 · " + lateText;
        };
        return new AttendanceDto.Row(a == null ? null : a.getId(), s.getId(), s.getWorker().getId(), s.getWorker().getName(),
                s.getWorkDate().toString(), TimeText.format(s.getStartTime()), TimeText.formatEnd(s.getStartTime(), s.getEndTime()),
                a == null ? null : hm(a.getClockIn()), a == null ? null : hm(a.getClockOut()), worked(a), late, status, text,
                a != null && a.isEditedByOwner());
    }

    /** 기록한 뒤 근무표에서 그 근무가 바뀌거나 지워진 기록. 계획 시각은 기록할 때의 스냅샷이고 지각은 따지지 않는다. */
    private static AttendanceDto.Row orphan(Attendance a, String name) {
        return new AttendanceDto.Row(a.getId(), null, a.getWorkerId(), name, a.getWorkDate().toString(),
                TimeText.format(a.getPlannedStart()), TimeText.formatEnd(a.getPlannedStart(), a.getPlannedEnd()),
                hm(a.getClockIn()), hm(a.getClockOut()), worked(a), 0, ORPHAN, "근무표에 없는 기록", a.isEditedByOwner());
    }

    /** names 에 있는 사람의 남은 기록(맞는 근무가 없는 것)은 ORPHAN 줄로 붙인다. 날짜 → 계획 시작 → 이름 순. */
    private static List<AttendanceDto.Row> rows(List<Shift> planned, List<Attendance> stored, Map<Long, String> names, LocalDateTime now) {
        Map<String, Attendance> matched = match(planned, stored);
        List<AttendanceDto.Row> rows = new ArrayList<>();
        for (Shift s : planned) rows.add(row(s, matched.get(s.getId()), now));
        for (Attendance a : stored) {
            if (matched.containsValue(a)) continue;
            // 내일 근무를 자정 전에 미리 누른 기록은 아직 목록에 없는 근무의 것이라 건너뛴다
            if (names.containsKey(a.getWorkerId()) && !a.getWorkDate().isAfter(now.toLocalDate())) rows.add(orphan(a, names.get(a.getWorkerId())));
        }
        rows.sort(Comparator.comparing(AttendanceDto.Row::date).thenComparing(AttendanceDto.Row::start)
                .thenComparing(AttendanceDto.Row::staffName));
        return rows;
    }

    private static List<AttendanceDto.Total> totals(List<AttendanceDto.Row> rows) {
        Map<Long, int[]> sums = new LinkedHashMap<>();
        Map<Long, String> names = new HashMap<>();
        for (AttendanceDto.Row r : rows) {
            int[] t = sums.computeIfAbsent(r.staffId(), k -> new int[3]);
            names.put(r.staffId(), r.staffName());
            if (r.lateMinutes() > 0) t[0]++;
            if (NO_SHOW.equals(r.status())) t[1]++;
            if (r.workedMinutes() != null) t[2] += r.workedMinutes();
        }
        return sums.entrySet().stream()
                .map(e -> new AttendanceDto.Total(e.getKey(), names.get(e.getKey()), e.getValue()[0], e.getValue()[1], e.getValue()[2]))
                .sorted(Comparator.comparing(AttendanceDto.Total::staffName))
                .toList();
    }

    private Store myStore(Long userId) {
        return currentStore.find(userId)
                .orElseThrow(() -> ApiException.notFound("매장 정보를 찾을 수 없습니다."));
    }
}
