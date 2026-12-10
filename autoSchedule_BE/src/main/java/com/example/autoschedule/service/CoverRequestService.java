package com.example.autoschedule.service;

import com.example.autoschedule.dto.CoverRequestDto;
import com.example.autoschedule.dto.TimeText;
import com.example.autoschedule.entity.CoverRequest;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Shift;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Worker;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.CoverRequestRepository;
import com.example.autoschedule.repository.ScheduleRepository;
import com.example.autoschedule.repository.WorkerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 대타 요청. 알바생이 확정된 자기 근무(오늘 이후)를 빼 달라고 내면, 사장님이 다른 사람에게 넘기거나(승인) 거절한다.
 * 요청은 근무를 사람·날짜·시각으로 가리킨다. 확정본에 그 근무가 그대로 없으면(근무표 삭제·수정, 퇴사, 날짜 지남)
 * 읽거나 처리하기 전에 CLOSED 로 닫으므로, 달라진 근무를 승인하는 일이 없다.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class CoverRequestService {

    /** 한 사람이 동시에 열어 둘 수 있는 요청 수 */
    static final int MAX_OPEN = 5;
    /** 한 사람이 24시간 동안 낼 수 있는 요청 수(냈다 취소하기 반복을 막는다) */
    static final int MAX_PER_DAY = 20;
    /** 처리된 요청을 알바생에게 보여주는 기간(일) */
    private static final int SHOW_DAYS = 14;

    private final CoverRequestRepository requests;
    private final CurrentStore currentStore;
    private final ScheduleRepository scheduleRepository;
    private final WorkerRepository workerRepository;
    private final ScheduleService scheduleService;
    private final AttendanceService attendance;

    // ---------------------------------------------------------------- 알바생

    public CoverRequestDto.Mine create(Worker worker, CoverRequestDto.CreateRequest req) {
        Long storeId = worker.getStore().getId();
        // 남의 근무도 "없는 근무"로 답한다
        Shift shift = confirmedShifts(storeId).stream()
                .filter(s -> s.getId().equals(req.shiftId()) && s.getWorker().getId().equals(worker.getId())
                        && s.getStartTime() != null && s.getEndTime() != null)
                .findFirst().orElseThrow(() -> ApiException.notFound("근무를 찾을 수 없습니다."));
        if (shift.getWorkDate().isBefore(LocalDate.now())) {
            throw ApiException.badRequest("지난 근무는 대타를 요청할 수 없습니다.");
        }
        if (attendance.clockedOut(shift)) {
            throw ApiException.badRequest("이미 퇴근한 근무는 대타를 요청할 수 없습니다.");
        }
        Map<CoverRequest, Shift> open = open(storeId);
        if (open.containsValue(shift)) throw ApiException.conflict("이미 대타를 요청한 근무입니다.");
        if (open.keySet().stream().filter(r -> r.getWorkerId().equals(worker.getId())).count() >= MAX_OPEN) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "대타 요청은 한 번에 " + MAX_OPEN + "건까지 낼 수 있습니다.");
        }
        if (requests.countByWorkerIdAndCreatedAtAfter(worker.getId(), LocalDateTime.now().minusDays(1)) >= MAX_PER_DAY) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "대타 요청이 너무 많습니다. 내일 다시 시도해 주세요.");
        }
        CoverRequest r = new CoverRequest();
        r.setStoreId(storeId);
        r.setWorkerId(worker.getId());
        r.setWorkDate(shift.getWorkDate());
        r.setStartTime(shift.getStartTime());
        r.setEndTime(shift.getEndTime());
        r.setSummary(ScheduleService.describe(shift));
        r.setReason(req.reason() == null || req.reason().isBlank() ? null : req.reason().trim());
        r.setStatus(CoverRequest.OPEN);
        r.setCreatedAt(LocalDateTime.now());
        return mine(requests.save(r), shift);
    }

    public void cancel(Worker worker, Long id) {
        CoverRequest r = requests.findByIdAndWorkerId(id, worker.getId())
                .orElseThrow(() -> ApiException.notFound("요청을 찾을 수 없습니다."));
        resolve(requireOpen(r), CoverRequest.CANCELED);
    }

    /** 본인 요청: 열린 것 전부와 최근 2주 안에 처리된 것. 최신 먼저. */
    public List<CoverRequestDto.Mine> mine(Worker worker) {
        Map<CoverRequest, Shift> open = open(worker.getStore().getId());
        LocalDateTime since = LocalDateTime.now().minusDays(SHOW_DAYS);
        return requests.findTop30ByWorkerIdAndStatusNotOrderByCreatedAtDescIdDesc(worker.getId(), CoverRequest.CANCELED).stream()
                .filter(r -> CoverRequest.OPEN.equals(r.getStatus()) ? open.containsKey(r)
                        : r.getResolvedAt() != null && r.getResolvedAt().isAfter(since))
                .map(r -> mine(r, open.get(r))).toList();
    }

    // ---------------------------------------------------------------- 사장님

    /** 열린 요청과, 요청마다 넘겨받을 수 있는 재직자(요청한 사람 제외) 목록. */
    public List<CoverRequestDto.Pending> pending(Long userId) {
        Store store = currentStore.find(userId).orElse(null);
        if (store == null) return List.of(); // 가입 직후
        Map<CoverRequest, Shift> open = open(store.getId());
        if (open.isEmpty()) return List.of();
        List<Worker> active = workerRepository.findByStoreIdAndRetiredAtIsNullOrderById(store.getId());
        return open.entrySet().stream().map(e -> {
            CoverRequest r = e.getKey();
            Shift s = e.getValue();
            List<CoverRequestDto.Candidate> candidates = active.stream()
                    .filter(w -> !w.getId().equals(r.getWorkerId()))
                    .map(w -> new CoverRequestDto.Candidate(w.getId(), w.getName(),
                            scheduleService.reassignBlocker(s.getSchedule(), s, w)))
                    .toList();
            return new CoverRequestDto.Pending(r.getId(), r.getWorkerId(), s.getWorker().getName(), r.getWorkDate().toString(),
                    TimeText.format(r.getStartTime()), TimeText.formatEnd(r.getStartTime(), r.getEndTime()),
                    r.getSummary(), r.getReason(), r.getCreatedAt().toString(), candidates);
        }).toList();
    }

    /** 승인: 그 근무를 staffId 에게 넘긴다. 검증에 걸리면 던지고(롤백) 요청은 열린 채로 남는다. */
    public void approve(Long userId, Long id, Long staffId) {
        Store store = myStore(userId);
        CoverRequest r = requireOpen(owned(store, id));
        // 근무가 달라졌으면 여기서는 던지기만 한다(롤백). 다음 목록 조회가 CLOSED 로 닫는다
        Shift shift = find(confirmedShifts(store.getId()), r, LocalDate.now());
        if (shift == null) throw ApiException.conflict("근무가 바뀌어 처리할 수 없는 요청입니다. 새로 고쳐 주세요.");
        Worker to = workerRepository.findByIdAndStoreId(staffId, store.getId())
                .filter(w -> w.getRetiredAt() == null)
                .orElseThrow(() -> ApiException.badRequest("존재하지 않는 구성원입니다."));
        if (to.getId().equals(r.getWorkerId())) throw ApiException.badRequest("요청한 본인에게는 넘길 수 없습니다.");
        scheduleService.reassign(shift.getSchedule(), shift, to);
        resolve(r, CoverRequest.APPROVED);
    }

    public void decline(Long userId, Long id) {
        resolve(requireOpen(owned(myStore(userId), id)), CoverRequest.DECLINED);
    }

    // ---------------------------------------------------------------- 내부

    /**
     * 매장의 열린 요청과 그 요청이 가리키는 근무. 맞는 근무가 없는 요청은 CLOSED 로 닫고 뺀다.
     * 근무표를 고치는 쪽(저장·삭제·퇴사)에 손대지 않고 읽는 쪽에서 닫아, 어떤 경로로 바뀌어도 빠짐없이 걸린다.
     */
    private Map<CoverRequest, Shift> open(Long storeId) {
        Map<CoverRequest, Shift> live = new LinkedHashMap<>();
        List<CoverRequest> open = requests.findByStoreIdAndStatusOrderByWorkDateAscStartTimeAsc(storeId, CoverRequest.OPEN);
        if (open.isEmpty()) return live;
        List<Shift> shifts = confirmedShifts(storeId);
        LocalDate today = LocalDate.now();
        for (CoverRequest r : open) {
            Shift s = find(shifts, r, today);
            if (s == null) resolve(r, CoverRequest.CLOSED);
            else live.put(r, s);
        }
        return live;
    }

    /** 요청 때와 사람·날짜·시각이 같은 확정 근무. id 는 보지 않는다(변경 내역 비교와 같은 기준). 지난 날짜는 없는 것으로 본다. */
    private static Shift find(List<Shift> confirmed, CoverRequest r, LocalDate today) {
        if (r.getWorkDate().isBefore(today)) return null;
        return confirmed.stream()
                .filter(s -> s.getWorker().getId().equals(r.getWorkerId()) && s.getWorkDate().equals(r.getWorkDate())
                        && r.getStartTime().equals(s.getStartTime()) && r.getEndTime().equals(s.getEndTime()))
                .findFirst().orElse(null);
    }

    private List<Shift> confirmedShifts(Long storeId) {
        return scheduleRepository.findByStoreIdOrderByTargetYearMonthDesc(storeId).stream()
                .filter(s -> s.getStatus() == Schedule.Status.CONFIRMED)
                .flatMap(s -> s.getShifts().stream())
                .filter(s -> s.getStatus() == Shift.Status.NORMAL)
                .toList();
    }

    private static CoverRequestDto.Mine mine(CoverRequest r, Shift shift) {
        return new CoverRequestDto.Mine(r.getId(), shift == null ? null : shift.getId(), r.getWorkDate().toString(),
                r.getSummary(), r.getReason(), r.getStatus(), r.getCreatedAt().toString());
    }

    private static CoverRequest requireOpen(CoverRequest r) {
        if (!CoverRequest.OPEN.equals(r.getStatus())) throw ApiException.conflict("이미 처리된 요청입니다.");
        return r;
    }

    private static void resolve(CoverRequest r, String status) {
        r.setStatus(status);
        r.setResolvedAt(LocalDateTime.now());
    }

    private Store myStore(Long userId) {
        return currentStore.find(userId)
                .orElseThrow(() -> ApiException.notFound("매장 정보를 찾을 수 없습니다."));
    }

    private CoverRequest owned(Store store, Long id) {
        return requests.findByIdAndStoreId(id, store.getId())
                .orElseThrow(() -> ApiException.notFound("요청을 찾을 수 없습니다."));
    }
}
