package com.example.autoschedule.service;

import com.example.autoschedule.dto.StaffDto;
import com.example.autoschedule.entity.Part;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Weekday;
import com.example.autoschedule.entity.Worker;
import com.example.autoschedule.entity.WorkerAvailability;
import com.example.autoschedule.entity.WorkerMonthAvailability;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.repository.AttendanceRepository;
import com.example.autoschedule.repository.CoverRequestRepository;
import com.example.autoschedule.repository.ScheduleChangeRepository;
import com.example.autoschedule.repository.ScheduleRepository;
import com.example.autoschedule.repository.ShiftRepository;
import com.example.autoschedule.repository.WorkerAvailabilityRepository;
import com.example.autoschedule.repository.WorkerRepository;
import com.example.autoschedule.util.TimeCodec;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 로그인한 사용자의 매장에 속한 직원/알바생만 다룬다. 남의 구성원은 없는 것처럼 404 로 응답한다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StaffService {

    private static final int DAYS = Weekday.values().length;
    private static final int MAX_WEEKLY_HOURS_OVER_5 = 52;
    static final int MAX_STAFF = 100;
    private static final int HOURS_PER_WEEK = 24 * 7;
    static final int MONTHS_AHEAD = 12;

    private final CurrentStore currentStore;
    private final WorkerRepository workerRepository;
    private final WorkerAvailabilityRepository availabilityRepository;
    private final StoreService storeService;
    private final ShiftRepository shiftRepository;
    private final ScheduleRepository scheduleRepository;
    private final ReportService reportService;
    private final ScheduleChangeRepository changeRepository;
    private final CoverRequestRepository coverRequestRepository;
    private final AttendanceRepository attendanceRepository;

    /** 매장이 아직 없으면 빈 목록을 돌려준다. */
    public List<StaffDto.Response> list(Long userId) {
        Optional<Store> store = currentStore.find(userId);
        if (store.isEmpty()) {
            return List.of();
        }
        List<Worker> workers = workerRepository.findByStoreIdOrderById(store.get().getId());
        if (workers.isEmpty()) {
            return List.of();
        }
        List<Long> ids = workers.stream().map(Worker::getId).toList();
        Map<Long, List<WorkerAvailability>> rows = availabilityRepository.findByWorkerIdIn(ids).stream()
                .collect(Collectors.groupingBy(a -> a.getWorker().getId()));
        Map<Long, List<WorkerMonthAvailability>> monthRows = availabilityRepository.findMonthRowsByWorkerIdIn(ids).stream()
                .collect(Collectors.groupingBy(a -> a.getWorker().getId()));
        return workers.stream().map(w -> toResponse(w, rows.getOrDefault(w.getId(), List.of()),
                monthRows.getOrDefault(w.getId(), List.of()))).toList();
    }

    @Transactional
    public StaffDto.Response create(Long userId, StaffDto.Request request) {
        // 매장 설정을 열기 전에 직원부터 등록해도 되도록, 매장이 없으면 기본 매장을 만든다.
        Store store = storeService.ensureStore(userId);
        if (workerRepository.countByStoreId(store.getId()) >= MAX_STAFF) {
            throw ApiException.conflict("구성원은 매장당 최대 " + MAX_STAFF + "명까지 등록할 수 있습니다.");
        }
        Worker worker = new Worker();
        worker.setStore(store);
        StaffDto.Response saved = write(store, worker, request);
        storeService.refreshScale(store);
        refreshSchedules(store);
        return saved;
    }

    @Transactional
    public StaffDto.Response update(Long userId, Long workerId, StaffDto.Request request) {
        Store store = myStore(userId);
        StaffDto.Response saved = write(store, owned(store, workerId), request);
        refreshSchedules(store); // 시급이 바뀌면 인건비가 바뀐다
        return saved;
    }

    /** worker_availability 는 cascade 로 함께 지워지고, 근무·연차는 먼저 지운다(프론트 mock 과 같음). */
    @Transactional
    public void delete(Long userId, Long workerId) {
        Store store = myStore(userId);
        Worker worker = owned(store, workerId);
        // 메모리의 근무표에서도 그 사람의 근무를 빼야 아래 합계 재계산이 삭제 결과와 같다
        List<Schedule> schedules = scheduleRepository.findByStoreIdOrderByTargetYearMonthDesc(store.getId());
        schedules.forEach(s -> s.getShifts().removeIf(x -> x.getWorker().getId().equals(worker.getId())));
        shiftRepository.deleteByWorkerId(worker.getId());
        changeRepository.deleteByWorkerId(worker.getId());
        coverRequestRepository.deleteByWorkerId(worker.getId());
        attendanceRepository.deleteByWorkerId(worker.getId());
        workerRepository.delete(worker);
        workerRepository.flush();
        storeService.refreshScale(store);
        reportService.refreshAll(store, schedules);
    }

    /**
     * 퇴사 처리: 삭제와 달리 지난 근무와 인건비 기록은 남긴다. 오늘 뒤의 근무는 모든 근무표에서 빼고,
     * 새 배치·사업장 규모·알바생 링크에서 제외한다(PIN 도 지운다).
     */
    @Transactional
    public StaffDto.Response retire(Long userId, Long workerId) {
        Store store = myStore(userId);
        Worker worker = owned(store, workerId);
        LocalDate today = LocalDate.now();
        worker.setRetiredAt(today);
        worker.setPinHash(null);
        List<Schedule> schedules = scheduleRepository.findByStoreIdOrderByTargetYearMonthDesc(store.getId());
        schedules.forEach(s -> s.getShifts().removeIf(
                x -> x.getWorker().getId().equals(worker.getId()) && x.getWorkDate().isAfter(today)));
        workerRepository.saveAndFlush(worker);
        storeService.refreshScale(store);
        reportService.refreshAll(store, schedules);
        return view(worker);
    }

    /** 퇴사 취소. 빠진 근무는 돌아오지 않는다. */
    @Transactional
    public StaffDto.Response restore(Long userId, Long workerId) {
        Store store = myStore(userId);
        Worker worker = owned(store, workerId);
        worker.setRetiredAt(null);
        workerRepository.saveAndFlush(worker);
        storeService.refreshScale(store);
        refreshSchedules(store);
        return view(worker);
    }

    /** PIN 을 지운다. 그 알바생은 링크에서 PIN 을 다시 정해야 하고, 받아 둔 로그인은 끊긴다. */
    @Transactional
    public void resetPin(Long userId, Long workerId) {
        owned(myStore(userId), workerId).setPinHash(null);
    }

    /** 알바생 링크에서 본인 정보를 읽는다. */
    public StaffDto.Response view(Worker worker) {
        return toResponse(worker, worker.getAvailability(), worker.getMonthAvailability());
    }

    /**
     * 알바생이 링크에서 낸 가능 시간. 직원(고정 근무)은 휴무 요청만 받는다.
     * month(YYYY-MM)가 있으면 그 달 표만 바꾸고 기본 표는 그대로 둔다. 없으면 기본 표를 바꾼다.
     * 지난 휴무 요청은 그대로 두고 오늘부터의 날짜만 낸 값으로 바꾼다.
     */
    @Transactional
    public StaffDto.Response submitAvailability(Worker worker, String month, List<List<String>> availableParts,
                                                List<String> daysOff) {
        String target = month == null ? null : inRange(parseMonth(month)).toString();
        if (target != null && availableParts == null) {
            throw ApiException.badRequest("그 달에 가능한 파트를 보내 주세요.");
        }
        if (!worker.isFullTime()) {
            if (target != null) {
                putMonth(worker.getStore(), worker, target, availableParts);
            } else {
                List<WorkerAvailability> rows = partRows(worker.getStore(), worker, availableParts);
                worker.getAvailability().clear();
                worker.getAvailability().addAll(rows);
            }
        }
        LocalDate today = LocalDate.now();
        Set<LocalDate> requested = parseDaysOff(daysOff);
        worker.getDaysOff().removeIf(d -> !d.isBefore(today));
        requested.stream().filter(d -> !d.isBefore(today)).forEach(worker.getDaysOff()::add);
        worker.setAvailabilitySubmittedAt(java.time.LocalDateTime.now());
        workerRepository.saveAndFlush(worker);
        return view(worker);
    }

    /** 알바생이 링크에서 그 달 표를 지운다: 그 달은 다시 기본 표를 따른다. */
    @Transactional
    public StaffDto.Response removeMonth(Worker worker, String month) {
        String target = parseMonth(month).toString();
        worker.getMonthAvailability().removeIf(r -> r.getTargetMonth().equals(target));
        workerRepository.saveAndFlush(worker);
        return view(worker);
    }

    // ---- 내부 ----

    /** 저장된 근무표 합계를 다시 계산한다. 규모(5인 이상 가산수당)와 시급이 바뀌면 값이 달라진다. */
    private void refreshSchedules(Store store) {
        reportService.refreshAll(store, scheduleRepository.findByStoreIdOrderByTargetYearMonthDesc(store.getId()));
    }

    private Store myStore(Long userId) {
        return currentStore.find(userId).orElseThrow(() -> ApiException.notFound("매장 정보를 찾을 수 없습니다."));
    }

    private Worker owned(Store store, Long workerId) {
        return workerRepository.findByIdAndStoreId(workerId, store.getId())
                .orElseThrow(() -> ApiException.notFound("구성원을 찾을 수 없습니다."));
    }

    private StaffDto.Response write(Store store, Worker worker, StaffDto.Request r) {
        boolean partTime = r.employmentType() == Worker.EmploymentType.PART_TIME;

        worker.setName(r.name().trim());
        worker.setEmploymentType(r.employmentType());
        worker.setTitle(blankToNull(r.title()));
        worker.setHourlyWage(r.hourlyWage());
        worker.setPhone(blankToNull(r.phone()));
        worker.setMinor(Boolean.TRUE.equals(r.isMinor()));
        if (r.deductionType() != null) worker.setDeductionType(r.deductionType()); // 새 구성원은 엔티티 기본값 NONE
        // 직원은 계약 주 근로시간, 알바생은 희망 주간 근무시간만 쓴다.
        worker.setContractWeeklyHours(partTime ? null : r.contractWeeklyHours());
        Integer min = null;
        Integer max = null;
        if (partTime && r.preferredWeeklyHours() != null) {
            if (r.preferredWeeklyHours().size() != 2 || r.preferredWeeklyHours().get(0) > r.preferredWeeklyHours().get(1)) {
                throw ApiException.badRequest("희망 근무시간은 최소와 최대 순서로 입력해 주세요.");
            }
            min = r.preferredWeeklyHours().get(0);
            max = r.preferredWeeklyHours().get(1);
        }
        worker.setMinWeeklyHours(min);
        worker.setMaxWeeklyHours(max);
        validateWeeklyHours(store, worker);

        List<WorkerAvailability> rows = partTime
                ? partRows(store, worker, r.availableParts())
                : fixedRows(worker, r.workHours());
        worker.getDaysOff().clear();
        worker.getDaysOff().addAll(parseDaysOff(r.daysOff()));
        worker.getAvailability().clear();
        worker.getAvailability().addAll(rows);
        if (!partTime) {
            worker.getMonthAvailability().clear();
        } else if (r.monthParts() != null) {
            replaceMonths(store, worker, r.monthParts());
        }
        workerRepository.saveAndFlush(worker);
        return toResponse(worker, rows, worker.getMonthAvailability());
    }

    /**
     * 사장님 저장: 보낸 달별 표로 통째로 바꾼다(빠진 달은 지운다). monthParts 가 없는 요청은 건드리지 않는다.
     * 이미 저장돼 있던 달은 지난 달이어도 그대로 받는다(지난 근무표 검증에 쓰인다). 새로 만드는 달만 범위를 본다.
     */
    private void replaceMonths(Store store, Worker worker, Map<String, List<List<String>>> monthParts) {
        Set<String> stored = worker.getMonthAvailability().stream()
                .map(WorkerMonthAvailability::getTargetMonth).collect(Collectors.toSet());
        Map<String, List<List<String>>> tables = new java.util.TreeMap<>();
        monthParts.forEach((month, table) -> {
            YearMonth ym = parseMonth(month);
            if (table == null) {
                return; // null 은 그 달 표 삭제
            }
            tables.put((stored.contains(ym.toString()) ? ym : inRange(ym)).toString(), table);
        });
        worker.getMonthAvailability().clear();
        tables.forEach((month, table) -> putMonth(store, worker, month, table));
    }

    /** 그 달 표를 바꾼다. 칸이 하나도 없어도 표식 행이 남아 "그 달은 불가"가 된다. */
    private void putMonth(Store store, Worker worker, String month, List<List<String>> table) {
        List<WorkerAvailability> cells = partRows(store, worker, table);
        worker.getMonthAvailability().removeIf(r -> r.getTargetMonth().equals(month));
        worker.getMonthAvailability().add(new WorkerMonthAvailability(worker, month, null, null));
        for (WorkerAvailability c : cells) {
            worker.getMonthAvailability().add(new WorkerMonthAvailability(worker, month, c.getDayOfWeek(), c.getPart()));
        }
    }

    static YearMonth parseMonth(String raw) {
        try {
            if (raw != null && raw.matches("\\d{4}-\\d{2}")) {
                return YearMonth.parse(raw);
            }
        } catch (DateTimeParseException e) {
            // 아래에서 같은 메시지로 거절한다
        }
        throw ApiException.badRequest("달은 YYYY-MM 형식이어야 합니다: " + raw);
    }

    /** 달별 표를 새로 만들 수 있는 범위: 지난달부터 12개월 뒤까지 */
    static YearMonth inRange(YearMonth month) {
        YearMonth now = YearMonth.now();
        if (month.isBefore(now.minusMonths(1)) || month.isAfter(now.plusMonths(MONTHS_AHEAD))) {
            throw ApiException.badRequest("달별 가능 시간은 지난달부터 " + MONTHS_AHEAD + "개월 뒤까지만 정할 수 있습니다.");
        }
        return month;
    }

    /**
     * 주 근로시간 상한. 5인 이상 사업장은 1주 40시간 + 연장 12시간 = 52시간을 넘길 수 없고(근로기준법 제50조·제53조),
     * 5인 미만은 이 한도가 적용되지 않지만 일주일(168시간)을 넘는 값은 입력할 수 없다.
     * 시급이 최저임금 미만인 경우는 막지 않는다(경고는 화면에서 보여준다).
     */
    private static void validateWeeklyHours(Store store, Worker worker) {
        int limit = store.getScale() == Store.Scale.OVER_5 ? MAX_WEEKLY_HOURS_OVER_5 : HOURS_PER_WEEK;
        for (Integer hours : new Integer[]{worker.getContractWeeklyHours(), worker.getMaxWeeklyHours()}) {
            if (hours != null && hours > limit) {
                throw ApiException.badRequest(store.getScale() == Store.Scale.OVER_5
                        ? "5인 이상 사업장은 주 52시간을 넘길 수 없습니다."
                        : "주 근로시간은 168시간을 넘길 수 없습니다.");
            }
        }
    }

    /** 알바생: 요일별 가능 파트 id 목록 → (요일, 파트) 한 줄씩. */
    private List<WorkerAvailability> partRows(Store store, Worker worker, List<List<String>> availableParts) {
        List<WorkerAvailability> rows = new ArrayList<>();
        if (availableParts == null) {
            return rows;
        }
        if (availableParts.size() > DAYS) {
            throw ApiException.badRequest("가능 파트는 요일별 7개까지 입력할 수 있습니다.");
        }
        Map<Long, Part> parts = store.getParts().stream().collect(Collectors.toMap(Part::getId, Function.identity()));
        for (int day = 0; day < availableParts.size(); day++) {
            List<String> ids = availableParts.get(day);
            if (ids == null) {
                continue;
            }
            Set<Long> seen = new HashSet<>();
            for (String id : ids) {
                Part part = parts.get(parseId(id));
                if (part == null) {
                    throw ApiException.badRequest("존재하지 않는 파트입니다: " + id);
                }
                if (seen.add(part.getId())) {
                    WorkerAvailability row = new WorkerAvailability();
                    row.setWorker(worker);
                    row.setDayOfWeek(Weekday.values()[day]);
                    row.setPart(part);
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    /** 직원: 요일별 고정 출퇴근 시각(null = 쉬는 날) → 있는 요일만 한 줄씩. */
    private List<WorkerAvailability> fixedRows(Worker worker, List<StaffDto.WorkTime> workHours) {
        List<WorkerAvailability> rows = new ArrayList<>();
        if (workHours == null) {
            return rows;
        }
        if (workHours.size() > DAYS) {
            throw ApiException.badRequest("고정 근무는 요일별 7개까지 입력할 수 있습니다.");
        }
        for (int day = 0; day < workHours.size(); day++) {
            StaffDto.WorkTime time = workHours.get(day);
            if (time == null) {
                continue;
            }
            WorkerAvailability row = new WorkerAvailability();
            row.setWorker(worker);
            row.setDayOfWeek(Weekday.values()[day]);
            LocalTime start = TimeCodec.start(time.start());
            row.setStartTime(start);
            row.setEndTime(TimeCodec.end(start, time.end()));
            rows.add(row);
        }
        return rows;
    }

    /** 요일 7칸짜리 빈 표 */
    private static List<List<String>> emptyTable() {
        List<List<String>> table = new ArrayList<>();
        for (int i = 0; i < DAYS; i++) {
            table.add(new ArrayList<>());
        }
        return table;
    }

    private StaffDto.Response toResponse(Worker w, List<WorkerAvailability> rows, List<WorkerMonthAvailability> monthRows) {
        List<List<String>> availableParts = emptyTable();
        Map<String, List<List<String>>> monthParts = new java.util.TreeMap<>();
        for (WorkerMonthAvailability row : monthRows) {
            List<List<String>> table = monthParts.computeIfAbsent(row.getTargetMonth(), k -> emptyTable());
            if (row.getPart() != null && row.getDayOfWeek() != null) {
                table.get(row.getDayOfWeek().ordinal()).add(String.valueOf(row.getPart().getId()));
            }
        }
        List<StaffDto.WorkTime> workHours = null;
        for (WorkerAvailability row : rows) {
            int day = row.getDayOfWeek().ordinal();
            if (row.getPart() != null) {
                availableParts.get(day).add(String.valueOf(row.getPart().getId()));
            } else if (row.getStartTime() != null && row.getEndTime() != null) {
                if (workHours == null) {
                    workHours = new ArrayList<>(Collections.nCopies(DAYS, null));
                }
                workHours.set(day, new StaffDto.WorkTime(TimeCodec.formatStart(row.getStartTime()),
                        TimeCodec.formatEnd(row.getStartTime(), row.getEndTime())));
            }
        }
        List<Integer> preferred = w.getMinWeeklyHours() != null && w.getMaxWeeklyHours() != null
                ? List.of(w.getMinWeeklyHours(), w.getMaxWeeklyHours()) : null;
        // 프론트 타입이 title/phone 을 string 으로 보므로 비어 있으면 빈 문자열로 돌려준다.
        return new StaffDto.Response(w.getId(), w.getName(), w.getEmploymentType(), orEmpty(w.getTitle()), w.getHourlyWage(),
                w.isMinor(), w.getContractWeeklyHours(), preferred, availableParts, workHours, orEmpty(w.getPhone()),
                w.getDaysOff().stream().sorted().map(LocalDate::toString).toList(),
                w.getPinHash() != null,
                w.getAvailabilitySubmittedAt() == null ? null : w.getAvailabilitySubmittedAt().toString(),
                w.getRetiredAt() == null ? null : w.getRetiredAt().toString(),
                monthParts, w.getDeductionType());
    }

    /** 휴무 요청 날짜 문자열을 검사해 중복 없이 돌려준다. 없으면 빈 집합. */
    static Set<LocalDate> parseDaysOff(List<String> raw) {
        Set<LocalDate> out = new HashSet<>();
        if (raw == null) {
            return out;
        }
        for (String s : raw) {
            try {
                out.add(LocalDate.parse(s));
            } catch (DateTimeParseException | NullPointerException e) {
                throw ApiException.badRequest("휴무 날짜는 YYYY-MM-DD 형식이어야 합니다: " + s);
            }
        }
        return out;
    }

    private static Long parseId(String id) {
        try {
            return Long.valueOf(id);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("파트 id가 올바르지 않습니다: " + id);
        }
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
