package com.example.autoschedule.service;

import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.dto.ScheduleDto.LeaveBody;
import com.example.autoschedule.dto.ScheduleDto.ShiftBody;
import com.example.autoschedule.dto.TimeText;
import com.example.autoschedule.entity.*;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.exception.ApiExceptionHandler;
import com.example.autoschedule.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.format.TextStyle;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 근무표 업무 로직.
 * <ul>
 *   <li>직원(FULL_TIME): 파트 없이 15분 단위 출퇴근 시간으로 지정. 시간 미정(tentative) 허용.</li>
 *   <li>알바생(PART_TIME): 파트 id 로 지정하며 시각은 파트 시각으로 덮어쓴다.</li>
 *   <li>모든 저장 경로에서 휴게시간을 계산하고 {@link ShiftValidator} 하드 제약을 통과해야 한다.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class ScheduleService {

    private final CurrentStore currentStore;
    private final ScheduleRepository scheduleRepository;
    private final ShiftRepository shiftRepository;
    private final WorkerRepository workerRepository;
    private final PartRepository partRepository;
    private final WorkerAvailabilityRepository availabilityRepository;
    private final ReportService reportService;

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public List<ScheduleDto.Response> list(Long userId) {
        // 매장이 아직 없으면(가입 직후 매장 조회와 동시에 불릴 때) 빈 목록
        return currentStore.find(userId)
                .map(store -> reportService.toResponses(store,
                        scheduleRepository.findByStoreIdOrderByTargetYearMonthDesc(store.getId())))
                .orElse(List.of());
    }

    @Transactional(readOnly = true)
    public ScheduleDto.Response get(Long userId, Long scheduleId) {
        Schedule schedule = ownedSchedule(userId, scheduleId);
        return reportService.toResponse(schedule.getStore(), schedule);
    }

    // ---------------------------------------------------------------- 생성 / 확정

    /** 직접 만들기. 같은 달 DRAFT 는 지우고 새로 만든다(CONFIRMED 는 유지). */
    @Transactional
    public ScheduleDto.Response create(Long userId, ScheduleDto.CreateRequest req) {
        Store store = currentStore.findLocked(userId)
                .orElseThrow(() -> ApiException.notFound("매장 정보를 찾을 수 없습니다."));
        YearMonth ym = YearMonth.from(req.getPeriodStart());
        discardDrafts(store.getId(), ym);

        Schedule schedule = new Schedule();
        schedule.setStore(store);
        schedule.setTargetYearMonth(ym.toString());
        schedule.setStatus(Schedule.Status.DRAFT);
        schedule.setGenerationType(Schedule.GenerationType.MANUAL);
        schedule.setWeeklyHolidayPay(Schedule.WeeklyHolidayPay.ALLOW);
        schedule.setPriority(Schedule.Priority.FAIRNESS);
        schedule.setAiComment("");
        schedule.setUpdatedAt(LocalDateTime.now());

        if (req.isPrefillFixed()) prefillFixedStaff(store, schedule, ym);
        reportService.refresh(store, schedule);
        return reportService.toResponse(store, scheduleRepository.save(schedule));
    }

    /** 확정본도 지울 수 있다. 근무·연차는 cascade 로 함께 지워진다. */
    @Transactional
    public void delete(Long userId, Long scheduleId) {
        scheduleRepository.delete(ownedSchedule(userId, scheduleId));
    }

    /** 확정. 매장 락으로 같은 달 확정을 줄 세워, 동시에 두 개가 확정되지 않게 한다. */
    @Transactional
    public ScheduleDto.Response confirm(Long userId, Long scheduleId) {
        Store store = currentStore.findLocked(userId)
                .orElseThrow(() -> ApiException.notFound("매장 정보를 찾을 수 없습니다."));
        Schedule schedule = scheduleRepository.findByIdAndStoreId(scheduleId, store.getId())
                .orElseThrow(() -> ApiException.notFound("근무표를 찾을 수 없습니다."));
        requireConfirmable(schedule, scheduleRepository.findByStoreIdAndTargetYearMonthAndStatus(
                store.getId(), schedule.getTargetYearMonth(), Schedule.Status.CONFIRMED));
        schedule.setStatus(Schedule.Status.CONFIRMED);
        schedule.setUpdatedAt(LocalDateTime.now());
        scheduleRepository.flush(); // version 증가를 응답에 반영
        return reportService.toResponse(store, schedule);
    }

    /** 시간 미정 근무가 없고, 같은 달에 다른 확정본이 없어야 확정할 수 있다. */
    static void requireConfirmable(Schedule schedule, List<Schedule> confirmedSameMonth) {
        if (schedule.getShifts().stream().anyMatch(s -> s.getStatus() == Shift.Status.TENTATIVE)) {
            throw ApiException.conflict("시간 미정 근무가 있어 확정할 수 없습니다. 출퇴근 시간을 모두 정해 주세요.");
        }
        if (confirmedSameMonth.stream().anyMatch(c -> !c.getId().equals(schedule.getId()))) {
            throw ApiException.conflict(schedule.getTargetYearMonth()
                    + " 근무표는 이미 확정된 것이 있습니다. 기존 확정본을 삭제한 뒤 확정해 주세요.");
        }
    }

    // ---------------------------------------------------------------- 에디터 저장 (통째 교체)

    /**
     * PUT /schedules/{id}/shifts. shifts·leaves 를 통째로 교체한다.
     * 연차가 있는 날의 같은 사람 근무는 버린다(연차 등록 시 기존 근무 삭제 규칙).
     * 같은 id 를 삭제+삽입하면 flush 순서(insert 먼저)로 PK 충돌이 나므로, id 가 같은 행은 제자리 갱신한다.
     * 확정된 근무표도 이 경로로는 고칠 수 있고, 그때 바뀐 근무를 사람별로 schedule_changes 에 남긴다(알바생 링크에 표시).
     */
    @Transactional
    public ScheduleDto.Response saveAll(Long userId, Long scheduleId, ScheduleDto.SaveShiftsRequest req) {
        Schedule schedule = ownedSchedule(userId, scheduleId);
        boolean confirmed = schedule.getStatus() == Schedule.Status.CONFIRMED;
        if (req.getVersion() != null && req.getVersion() != schedule.getVersion()) {
            throw ApiException.conflict(ApiExceptionHandler.STALE_SCHEDULE);
        }
        // 확정본은 알바생이 보고 있다. 버전을 안 보낸 옛 화면이 남의 수정을 덮어쓰지 못하게 한다
        if (confirmed && req.getVersion() == null) {
            throw ApiException.conflict(ApiExceptionHandler.STALE_SCHEDULE);
        }
        Lookup lookup = lookup(schedule.getStore().getId());
        Map<String, Shift> existing = schedule.getShifts().stream()
                .collect(Collectors.toMap(Shift::getId, s -> s));

        List<Shift> incoming = new ArrayList<>();
        Set<String> leaveKeys = new HashSet<>();
        for (LeaveBody l : nullSafe(req.getLeaves())) {
            Shift leave = normalizeLeave(l, lookup.worker(l.getStaffId()));
            requireInMonth(schedule, leave);
            leaveKeys.add(leave.getWorker().getId() + "|" + leave.getWorkDate());
            incoming.add(leave);
        }
        for (ShiftBody b : nullSafe(req.getShifts())) {
            Worker worker = lookup.worker(b.getStaffId());
            Shift s = normalize(b, worker, lookup.part(b.getPartId()));
            requireInMonth(schedule, s);
            // 이미 저장된 근무가 그대로면(나중에 휴무가 추가됐어도) 다시 막지 않는다.
            Shift stored = existing.get(s.getId());
            boolean unchanged = stored != null && stored.getWorker().getId().equals(worker.getId())
                    && stored.getWorkDate().equals(s.getWorkDate());
            if (!unchanged) requireNotDayOff(worker, s.getWorkDate());
            if (!leaveKeys.contains(worker.getId() + "|" + s.getWorkDate())) incoming.add(s);
        }

        Set<String> seen = new HashSet<>();
        for (Shift s : incoming) {
            if (!seen.add(s.getId())) throw ApiException.badRequest("중복된 근무 ID가 있습니다.");
            if (!existing.containsKey(s.getId()) && shiftRepository.existsById(s.getId())) {
                throw ApiException.badRequest("이미 사용 중인 근무 ID입니다.");
            }
        }

        ShiftValidator.validate(incoming.stream().map(WorkBlock::of).toList());

        // 아래에서 저장된 근무를 제자리에서 고치므로, 비교는 그 전에 한다
        List<ScheduleChange> changes = List.of();
        if (confirmed) {
            if (incoming.stream().anyMatch(s -> s.getStatus() == Shift.Status.TENTATIVE)) {
                throw ApiException.conflict("확정된 근무표에는 시간 미정 근무를 넣을 수 없습니다. 출퇴근 시간을 정해 주세요.");
            }
            changes = changes(schedule, schedule.getShifts(), incoming, LocalDateTime.now());
            schedule.getChanges().addAll(changes);
        }

        schedule.getShifts().removeIf(s -> !seen.contains(s.getId()));
        for (Shift s : incoming) {
            Shift managed = existing.get(s.getId());
            if (managed == null) schedule.addShift(s);
            else copyInto(managed, s);
        }
        touch(schedule);
        scheduleRepository.flush(); // version 증가를 응답에 반영
        ScheduleDto.Response response = reportService.toResponse(schedule.getStore(), schedule);
        response.setChangedWorkers((int) changes.stream().map(c -> c.getWorker().getId()).distinct().count());
        return response;
    }

    /**
     * 확정본의 저장 전(before)·후(after) 근무를 비교해 사람별 변경 줄을 만든다. 연차·미정은 알바생 화면에 없어 보지 않는다.
     * 사람·날짜·시각·파트가 같으면 id 가 달라도 같은 근무다. 같은 id 가 같은 사람에게 남아 있으면 CHANGED, 아니면 REMOVED/ADDED.
     */
    static List<ScheduleChange> changes(Schedule schedule, Collection<Shift> before, Collection<Shift> after, LocalDateTime now) {
        Map<String, Shift> old = byContent(before);
        Map<String, Shift> next = byContent(after);
        Map<String, Shift> removed = new LinkedHashMap<>(); // id -> 사라진 근무
        old.forEach((key, s) -> {
            if (!next.containsKey(key)) removed.put(s.getId(), s);
        });
        List<ScheduleChange> out = new ArrayList<>();
        next.forEach((key, s) -> {
            if (old.containsKey(key)) return;
            Shift was = removed.get(s.getId());
            if (was != null && was.getWorker().getId().equals(s.getWorker().getId())) {
                removed.remove(s.getId());
                // 날짜가 그대로면 뒤쪽 날짜는 생략한다
                String to = was.getWorkDate().equals(s.getWorkDate()) ? slot(s) : describe(s);
                out.add(new ScheduleChange(schedule, s.getWorker(), now, ScheduleChange.CHANGED, s.getWorkDate(),
                        describe(was) + " → " + to));
            } else {
                out.add(new ScheduleChange(schedule, s.getWorker(), now, ScheduleChange.ADDED, s.getWorkDate(), describe(s)));
            }
        });
        removed.values().forEach(s -> out.add(
                new ScheduleChange(schedule, s.getWorker(), now, ScheduleChange.REMOVED, s.getWorkDate(), describe(s))));
        return out;
    }

    private static Map<String, Shift> byContent(Collection<Shift> shifts) {
        Map<String, Shift> map = new LinkedHashMap<>();
        for (Shift s : shifts) {
            if (s.getStatus() != Shift.Status.NORMAL) continue;
            map.putIfAbsent(s.getWorker().getId() + "|" + s.getWorkDate() + "|" + s.getStartTime() + "|" + s.getEndTime()
                    + "|" + (s.getPart() == null ? "" : s.getPart().getId()), s);
        }
        return map;
    }

    /** "1/5(화) 오픈 08:00–12:00" */
    static String describe(Shift s) {
        LocalDate d = s.getWorkDate();
        return d.getMonthValue() + "/" + d.getDayOfMonth()
                + "(" + d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN) + ") " + slot(s);
    }

    /** "오픈 08:00–12:00" (직원 근무는 시각만). 사람이 읽는 글이라 자정을 넘긴 종료는 "26:00" 대신 "다음날 02:00" 으로 쓴다(자정 정각은 "24:00"). */
    static String slot(Shift s) {
        String end = TimeText.formatEnd(s.getStartTime(), s.getEndTime());
        return (s.getPart() == null ? "" : s.getPart().getName() + " ")
                + TimeText.format(s.getStartTime()) + "–"
                + (end.compareTo("24:00") > 0 ? "다음날 " + TimeText.format(s.getEndTime()) : end);
    }

    // ---------------------------------------------------------------- 대타: 확정본의 근무 하나를 다른 사람에게 넘기기

    /**
     * 확정본의 근무 하나를 to 에게 넘긴다(대타 승인). 에디터 저장과 같은 정규화·검증을 거치고,
     * 같은 비교({@link #changes})로 넘긴 사람은 REMOVED, 받은 사람은 ADDED 를 남긴다. version 도 저장 때처럼 오른다.
     */
    @Transactional
    public void reassign(Schedule schedule, Shift target, Worker to) {
        Shift candidate = reassigned(schedule, target, to);
        List<Shift> after = new ArrayList<>(schedule.getShifts());
        after.remove(target);
        after.add(candidate);
        schedule.getChanges().addAll(changes(schedule, schedule.getShifts(), after, LocalDateTime.now()));
        copyInto(target, candidate);
        touch(schedule);
    }

    /** to 가 이 근무를 넘겨받을 수 없으면 그 이유(검증 메시지), 받을 수 있으면 null. */
    public String reassignBlocker(Schedule schedule, Shift target, Worker to) {
        try {
            reassigned(schedule, target, to);
            return null;
        } catch (ApiException e) {
            return e.getMessage();
        }
    }

    /** 넘긴 뒤의 근무(비영속). 휴무 요청일이거나 받는 사람의 다른 근무와 규칙이 어긋나면 던진다. 직원이 받으면 파트 없는 근무가 된다. */
    private static Shift reassigned(Schedule schedule, Shift target, Worker to) {
        ShiftBody body = ShiftBody.from(target);
        body.setStaffId(to.getId());
        if (to.isFullTime()) body.setPartId(null);
        Shift candidate = normalize(body, to, to.isFullTime() ? null : target.getPart());
        // normalize 는 파트의 지금 시각으로 맞춘다. 확정 뒤 파트 시각이 바뀌었으면 사장님이 승인한 것과 다른 근무가 된다
        if (!candidate.getStartTime().equals(target.getStartTime()) || !candidate.getEndTime().equals(target.getEndTime())) {
            throw ApiException.conflict("이 파트의 시간이 근무표를 확정한 뒤 바뀌었습니다. 근무표에서 직접 고쳐 주세요.");
        }
        requireNotDayOff(to, candidate.getWorkDate());
        // 받는 사람의 근무만 본다: 다른 사람의 기존 문제 때문에 막히지 않게
        List<WorkBlock> blocks = schedule.getShifts().stream()
                .filter(s -> s != target && s.getWorker().getId().equals(to.getId()))
                .map(WorkBlock::of).collect(Collectors.toCollection(ArrayList::new));
        blocks.add(WorkBlock.of(candidate));
        ShiftValidator.validate(blocks);
        return candidate;
    }

    // ---------------------------------------------------------------- 개별 근무 블록

    @Transactional
    public ShiftBody addShift(Long userId, Long scheduleId, ShiftBody body) {
        Schedule schedule = editableSchedule(userId, scheduleId);
        Lookup lookup = lookup(schedule.getStore().getId());
        Shift s = normalize(body, lookup.worker(body.getStaffId()), lookup.part(body.getPartId()));
        requireInMonth(schedule, s);
        requireNotDayOff(s.getWorker(), s.getWorkDate());
        if (shiftRepository.existsById(s.getId())) throw ApiException.badRequest("이미 사용 중인 근무 ID입니다.");

        validateWith(schedule, null, s);
        schedule.addShift(s);
        touch(schedule);
        return ShiftBody.from(s);
    }

    @Transactional
    public ShiftBody updateShift(Long userId, Long scheduleId, String shiftId, ShiftBody body) {
        Schedule schedule = editableSchedule(userId, scheduleId);
        Shift target = findShift(schedule, shiftId);
        Lookup lookup = lookup(schedule.getStore().getId());
        body.setId(shiftId);
        Shift candidate = normalize(body, lookup.worker(body.getStaffId()), lookup.part(body.getPartId()));

        requireInMonth(schedule, candidate);
        requireNotDayOff(candidate.getWorker(), candidate.getWorkDate());
        validateWith(schedule, shiftId, candidate);
        copyInto(target, candidate);
        touch(schedule);
        return ShiftBody.from(target);
    }

    /** 근무든 연차든 id 로 삭제한다(연차도 shifts 행). */
    @Transactional
    public void deleteShift(Long userId, Long scheduleId, String shiftId) {
        Schedule schedule = editableSchedule(userId, scheduleId);
        Shift target = findShift(schedule, shiftId);
        schedule.getShifts().remove(target);
        touch(schedule);
    }

    /** 연차 등록: 그 날짜 같은 사람의 기존 근무를 삭제하고 연차(유급 8h)를 넣는다. */
    @Transactional
    public LeaveBody addLeave(Long userId, Long scheduleId, LeaveBody body) {
        Schedule schedule = editableSchedule(userId, scheduleId);
        Lookup lookup = lookup(schedule.getStore().getId());
        Shift leave = normalizeLeave(body, lookup.worker(body.getStaffId()));
        requireInMonth(schedule, leave);
        if (shiftRepository.existsById(leave.getId())) throw ApiException.badRequest("이미 사용 중인 근무 ID입니다.");

        schedule.getShifts().removeIf(s -> s.getWorker().getId().equals(leave.getWorker().getId())
                && s.getWorkDate().equals(leave.getWorkDate()));
        schedule.addShift(leave);
        touch(schedule);
        return LeaveBody.from(leave);
    }

    // ---------------------------------------------------------------- 정규화 (고용 형태별 + 휴게 계산)

    /** 요청 한 건을 저장 가능한 Shift(비영속)로 만든다. 고용 형태 규칙·휴게 계산·값 검증 포함. */
    static Shift normalize(ShiftBody b, Worker worker, Part part) {
        LocalDate date = parseDate(b.getDate());
        LocalTime start;
        LocalTime end;
        boolean tentative = b.isTentative();
        try {
            start = TimeText.parse(b.getStart());
            end = TimeText.parse(b.getEnd());
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("시간 형식이 올바르지 않습니다. (HH:MM)");
        }

        if (worker.isFullTime()) {
            if (part != null) throw ApiException.badRequest(worker.getName() + "님은 직원이라 파트가 아니라 출퇴근 시간으로 지정해야 합니다.");
            if (start == null && end == null) {
                if (!tentative) throw ApiException.badRequest(worker.getName() + "님의 출근·퇴근 시각을 입력하세요.");
            } else {
                requireQuarterHour(start, worker);
                requireQuarterHour(end, worker);
            }
        } else {
            if (tentative) throw ApiException.badRequest(worker.getName() + "님은 알바생이라 근무 시간 미정을 쓸 수 없습니다.");
            if (part != null) {
                start = part.getStartTime();
                end = part.getEndTime();
            } else if (start == null || end == null) {
                throw ApiException.badRequest(worker.getName() + "님은 알바생이라 파트를 지정해야 합니다.");
            } else {
                // 파트가 삭제돼 partId 가 null 이 된 기존 근무는 시각이 있을 때만 유지한다.
                requireQuarterHour(start, worker);
                requireQuarterHour(end, worker);
            }
        }
        if ((start == null) != (end == null)) {
            throw ApiException.badRequest("출근 시각과 퇴근 시각은 함께 입력해야 합니다.");
        }

        Shift s = new Shift();
        s.setId(blankToNull(b.getId()) == null ? UUID.randomUUID().toString() : b.getId());
        s.setWorker(worker);
        s.setPart(part);
        s.setWorkDate(date);
        s.setStatus(tentative ? Shift.Status.TENTATIVE : Shift.Status.NORMAL);

        if (start == null) {
            s.setBreakMinutes(0);
            return s;
        }
        int startMin = Minutes.ofStart(start);
        int endMin = Minutes.ofEnd(start, end);
        int span = endMin - startMin;
        if (span >= Minutes.DAY) throw ApiException.badRequest("퇴근 시각은 출근 시각과 달라야 합니다.");
        if (b.getBreakMinutes() < 0) throw ApiException.badRequest("휴게시간은 0분 이상이어야 합니다.");

        int breakMin = BreakCalculator.resolve(span, b.getBreakMinutes(), part == null ? null : part.getBreakMinutes());
        if (breakMin >= span) throw ApiException.badRequest("휴게시간이 근무 시간보다 길 수 없습니다.");

        Integer preferred;
        try {
            LocalTime bs = TimeText.parse(b.getBreakStart());
            preferred = bs == null ? null : Minutes.ofStart(bs);
            if (preferred != null && preferred < startMin) preferred += Minutes.DAY; // 자정 넘은 휴게
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("휴게 시작 시각 형식이 올바르지 않습니다. (HH:MM)");
        }
        Integer breakStart = BreakCalculator.placeBreakStart(startMin, endMin, breakMin, preferred);

        s.setStartTime(start);
        s.setEndTime(end);
        s.setBreakMinutes(breakMin);
        s.setBreakStartTime(breakStart == null ? null : Minutes.toTime(breakStart));
        return s;
    }

    static Shift normalizeLeave(LeaveBody b, Worker worker) {
        Shift s = new Shift();
        s.setId(blankToNull(b.getId()) == null ? UUID.randomUUID().toString() : b.getId());
        s.setWorker(worker);
        s.setWorkDate(parseDate(b.getDate()));
        s.setBreakMinutes(0);
        s.setStatus(Shift.Status.ANNUAL_LEAVE);
        return s;
    }

    /** 근무·연차 날짜는 근무표의 달 안이어야 한다. */
    static void requireInMonth(Schedule schedule, Shift s) {
        if (!YearMonth.from(s.getWorkDate()).toString().equals(schedule.getTargetYearMonth())) {
            throw ApiException.badRequest(schedule.getTargetYearMonth() + " 근무표 기간 밖의 날짜입니다: " + s.getWorkDate());
        }
    }

    /** 휴무 요청일에는 근무를 넣을 수 없다. */
    static void requireNotDayOff(Worker worker, LocalDate date) {
        if (worker.getDaysOff().contains(date)) {
            throw ApiException.conflict(worker.getName() + "님의 휴무 요청일입니다: " + date);
        }
    }

    private static void requireQuarterHour(LocalTime t, Worker worker) {
        if (t != null && (t.getMinute() % 15 != 0 || t.getSecond() != 0)) {
            throw ApiException.badRequest(worker.getName() + "님의 출퇴근 시각은 15분 단위로 입력하세요.");
        }
    }

    // ---------------------------------------------------------------- 직접 만들기: 고정 근무(직원 시각, 알바생 파트) 미리 채우기

    private void prefillFixedStaff(Store store, Schedule schedule, YearMonth ym) {
        List<Worker> staff = workerRepository.findByStoreIdAndRetiredAtIsNullOrderById(store.getId());
        if (staff.isEmpty()) return;

        // 직원: 요일별 고정 출퇴근 시각, 알바생: 요일별 고정 근무 파트 (프론트 fixedShifts 와 같음)
        Map<Long, Map<Weekday, WorkerAvailability>> fixed = new HashMap<>();
        List<Long> staffIds = staff.stream().map(Worker::getId).toList();
        List<WorkerAvailability> rows = availabilityRepository.findByWorkerIdIn(staffIds);
        for (WorkerAvailability a : rows) {
            if (a.getWorker().isFullTime() && a.getStartTime() != null && a.getEndTime() != null) {
                fixed.computeIfAbsent(a.getWorker().getId(), k -> new EnumMap<>(Weekday.class))
                        .put(a.getDayOfWeek(), a);
            }
        }
        // 알바생의 파트는 달별 표가 있으면 그 표로 채운다
        Map<Long, PartTables> tables = PartTables.of(rows, availabilityRepository.findMonthRowsByWorkerIdIn(staffIds));
        Map<Long, Part> partsById = store.getParts().stream().collect(Collectors.toMap(Part::getId, p -> p));
        Map<Weekday, StoreHours> hours = new EnumMap<>(Weekday.class);
        store.getHours().forEach(h -> hours.put(h.getDayOfWeek(), h));

        List<WorkBlock> accepted = new ArrayList<>();
        for (LocalDate d = ym.atDay(1); !d.isAfter(ym.atEndOfMonth()); d = d.plusDays(1)) {
            Weekday wd = Weekday.of(d.getDayOfWeek());
            StoreHours open = hours.get(wd);
            for (Worker w : staff) {
                if (w.getDaysOff().contains(d)) continue; // 휴무 요청일
                if (!w.isFullTime()) {
                    for (Long partId : tables.getOrDefault(w.getId(), PartTables.NONE).on(d)) {
                        Part part = partsById.get(partId);
                        if (part == null) continue;
                        ShiftBody body = ShiftBody.builder().staffId(w.getId()).date(d.toString())
                                .partId(String.valueOf(part.getId())).build();
                        prefill(schedule, accepted, body, w, part);
                    }
                    continue;
                }
                WorkerAvailability a = fixed.getOrDefault(w.getId(), Map.of()).get(wd);
                if (a == null) continue;
                if (open != null && !withinHours(a, open)) continue; // 영업시간을 벗어나는 날은 제외

                ShiftBody body = ShiftBody.builder().staffId(w.getId()).date(d.toString())
                        .start(TimeText.format(a.getStartTime()))
                        .end(TimeText.formatEnd(a.getStartTime(), a.getEndTime())).build();
                prefill(schedule, accepted, body, w, null);
            }
        }
    }

    /** 규칙(겹침 등)에 맞을 때만 근무를 넣는다. 맞지 않는 고정 근무는 미리 채우지 않는다. */
    private static void prefill(Schedule schedule, List<WorkBlock> accepted, ShiftBody body, Worker w, Part part) {
        try {
            Shift s = normalize(body, w, part);
            List<WorkBlock> trial = new ArrayList<>(accepted);
            trial.add(WorkBlock.of(s));
            ShiftValidator.validate(trial);
            accepted.add(WorkBlock.of(s));
            schedule.addShift(s);
        } catch (ApiException skip) {
            // 건너뛴다
        }
    }

    private static boolean withinHours(WorkerAvailability a, StoreHours h) {
        int open = Minutes.ofStart(h.getOpenTime());
        int close = Minutes.ofEnd(h.getOpenTime(), h.getCloseTime());
        return Minutes.ofStart(a.getStartTime()) >= open
                && Minutes.ofEnd(a.getStartTime(), a.getEndTime()) <= close;
    }

    // ---------------------------------------------------------------- 통계

    // total_work_hours / expected_labor_cost / holiday_pay_target_count 는 리포트와 같은 계산(ReportService)으로 채운다.
    private void touch(Schedule schedule) {
        reportService.refresh(schedule.getStore(), schedule);
        schedule.setUpdatedAt(LocalDateTime.now());
    }

    // ---------------------------------------------------------------- 내부 유틸

    /** 대상 근무를 (옛 버전 제외하고) 현재 근무표 전체와 함께 검증한다. */
    private void validateWith(Schedule schedule, String replacingId, Shift candidate) {
        List<WorkBlock> all = schedule.getShifts().stream()
                .filter(s -> !s.getId().equals(replacingId))
                .map(WorkBlock::of).collect(Collectors.toCollection(ArrayList::new));
        all.add(WorkBlock.of(candidate));
        ShiftValidator.validate(all);
    }

    private static void copyInto(Shift target, Shift src) {
        target.setWorker(src.getWorker());
        target.setPart(src.getPart());
        target.setWorkDate(src.getWorkDate());
        target.setStartTime(src.getStartTime());
        target.setEndTime(src.getEndTime());
        target.setBreakMinutes(src.getBreakMinutes());
        target.setBreakStartTime(src.getBreakStartTime());
        target.setStatus(src.getStatus());
    }

    private void discardDrafts(Long storeId, YearMonth ym) {
        List<Schedule> drafts = scheduleRepository.findByStoreIdAndTargetYearMonthAndStatus(
                storeId, ym.toString(), Schedule.Status.DRAFT);
        scheduleRepository.deleteAll(drafts);
        scheduleRepository.flush();
    }

    private Store myStore(Long userId) {
        return currentStore.find(userId)
                .orElseThrow(() -> ApiException.notFound("매장 정보를 찾을 수 없습니다."));
    }

    private Schedule ownedSchedule(Long userId, Long scheduleId) {
        Store store = myStore(userId);
        return scheduleRepository.findByIdAndStoreId(scheduleId, store.getId())
                .orElseThrow(() -> ApiException.notFound("근무표를 찾을 수 없습니다."));
    }

    private Schedule editableSchedule(Long userId, Long scheduleId) {
        Schedule schedule = ownedSchedule(userId, scheduleId);
        requireDraft(schedule);
        return schedule;
    }

    /** 확정된 근무표는 에디터 저장(saveAll) 말고는 수정할 수 없다. */
    static void requireDraft(Schedule schedule) {
        if (schedule.getStatus() == Schedule.Status.CONFIRMED) {
            throw ApiException.conflict("확정된 근무표는 수정할 수 없습니다.");
        }
    }

    private static Shift findShift(Schedule schedule, String shiftId) {
        return schedule.getShifts().stream().filter(s -> s.getId().equals(shiftId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("근무를 찾을 수 없습니다."));
    }

    private Lookup lookup(Long storeId) {
        Map<Long, Worker> workers = workerRepository.findByStoreIdOrderById(storeId).stream()
                .collect(Collectors.toMap(Worker::getId, w -> w));
        Map<Long, Part> parts = partRepository.findByStoreIdOrderByStartTime(storeId).stream()
                .collect(Collectors.toMap(Part::getId, p -> p));
        return new Lookup(workers, parts);
    }

    private record Lookup(Map<Long, Worker> workers, Map<Long, Part> parts) {
        Worker worker(Long id) {
            Worker w = id == null ? null : workers.get(id);
            if (w == null) throw ApiException.badRequest("존재하지 않는 구성원입니다.");
            return w;
        }

        /** partId 가 비어 있으면 null, 값이 있는데 이 매장 파트가 아니면 오류. */
        Part part(String partId) {
            if (blankToNull(partId) == null) return null;
            try {
                Part p = parts.get(Long.valueOf(partId));
                if (p != null) return p;
            } catch (NumberFormatException ignored) {
                // fall through
            }
            throw ApiException.badRequest("존재하지 않는 파트입니다.");
        }
    }

    private static LocalDate parseDate(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException | NullPointerException e) {
            throw ApiException.badRequest("날짜 형식이 올바르지 않습니다. (YYYY-MM-DD)");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static <T> List<T> nullSafe(List<T> list) {
        return list == null ? List.of() : list;
    }
}