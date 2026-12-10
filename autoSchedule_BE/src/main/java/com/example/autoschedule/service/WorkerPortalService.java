package com.example.autoschedule.service;

import com.example.autoschedule.auth.LoginThrottle;
import com.example.autoschedule.auth.jwt.JwtProvider;
import com.example.autoschedule.dto.AttendanceDto;
import com.example.autoschedule.dto.CoverRequestDto;
import com.example.autoschedule.dto.ScheduleDto;
import com.example.autoschedule.dto.WorkerPortalDto;
import com.example.autoschedule.entity.Schedule;
import com.example.autoschedule.entity.Shift;
import com.example.autoschedule.entity.Store;
import com.example.autoschedule.entity.Worker;
import com.example.autoschedule.exception.ApiException;
import com.example.autoschedule.repository.ScheduleChangeRepository;
import com.example.autoschedule.repository.ScheduleRepository;
import com.example.autoschedule.repository.StoreRepository;
import com.example.autoschedule.repository.WorkerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 알바생 링크: 계정 없이 매장 코드 + 이름 + 4자리 PIN 으로 들어온다.
 * 할 수 있는 일은 본인 가능 시간·휴무 요청 내기, 확정된 근무표 보기, 본인 근무의 대타 요청과 출근·퇴근 누르기뿐이다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkerPortalService {

    /** 보여줄 확정 근무표 수(최신 달부터) */
    private static final int MONTHS = 3;
    private static final int PIN_MARK = 8;
    /** 변경 내역을 보여주는 기간(일) */
    private static final int CHANGE_DAYS = 14;

    private final StoreRepository storeRepository;
    private final WorkerRepository workerRepository;
    private final ScheduleRepository scheduleRepository;
    private final ScheduleChangeRepository changeRepository;
    private final CoverRequestService coverRequests;
    private final AttendanceService attendance;
    private final StaffService staffService;
    private final StoreService storeService;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    private final LoginThrottle throttle;

    public WorkerPortalDto.Entry entry(String code) {
        Store store = store(code);
        return new WorkerPortalDto.Entry(store.getName(), names(store));
    }

    /** PIN 이 아직 없으면 지금 넣은 값으로 정한다. 있으면 맞는지 본다. 5번 틀리면 15분 막는다. */
    @Transactional
    public WorkerPortalDto.Session login(String code, WorkerPortalDto.LoginRequest request, String ip) {
        throttle.checkIp(LoginThrottle.Kind.PIN, ip);
        Store store = store(code);
        Worker worker = workerRepository.findByIdAndStoreId(request.staffId(), store.getId())
                .filter(w -> w.getRetiredAt() == null)
                .orElseThrow(() -> ApiException.notFound("구성원을 찾을 수 없습니다."));
        String key = "pin:" + worker.getId();
        throttle.checkAllowed(key);
        if (worker.getPinHash() == null) {
            worker.setPinHash(passwordEncoder.encode(request.pin()));
        } else if (!passwordEncoder.matches(request.pin(), worker.getPinHash())) {
            throttle.recordFailure(key);
            throttle.recordIpFailure(LoginThrottle.Kind.PIN, ip);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "PIN이 맞지 않습니다.");
        }
        throttle.reset(key);
        return new WorkerPortalDto.Session(jwtProvider.createWorkerToken(worker.getId(), mark(worker), codeMark(store.getShareCode())),
                worker.getId(), worker.getName());
    }

    public WorkerPortalDto.Me me(String code, String token) {
        Worker worker = worker(code, token);
        return new WorkerPortalDto.Me(worker.getStore().getName(), WorkerPortalDto.MyStaff.from(staffService.view(worker)),
                storeService.partItems(worker.getStore()));
    }

    @Transactional
    public WorkerPortalDto.Me submit(String code, String token, WorkerPortalDto.AvailabilityRequest request) {
        Worker worker = worker(code, token);
        return new WorkerPortalDto.Me(worker.getStore().getName(),
                WorkerPortalDto.MyStaff.from(staffService.submitAvailability(worker, request.month(), request.availableParts(), request.daysOff())),
                storeService.partItems(worker.getStore()));
    }

    /** 그 달만의 가능 시간을 지우고 기본 표로 되돌린다. */
    @Transactional
    public WorkerPortalDto.Me removeMonth(String code, String token, String month) {
        Worker worker = worker(code, token);
        return new WorkerPortalDto.Me(worker.getStore().getName(), WorkerPortalDto.MyStaff.from(staffService.removeMonth(worker, month)),
                storeService.partItems(worker.getStore()));
    }

    /** 확정본만 보여준다. 작성 중인 표는 사장님만 본다. 읽으면서 근무가 달라진 대타 요청을 닫으므로 읽기 전용이 아니다. */
    @Transactional
    public WorkerPortalDto.Schedules schedules(String code, String token) {
        Worker worker = worker(code, token);
        Store store = worker.getStore();
        List<WorkerPortalDto.Month> months = scheduleRepository.findByStoreIdOrderByTargetYearMonthDesc(store.getId()).stream()
                .filter(s -> s.getStatus() == Schedule.Status.CONFIRMED)
                .limit(MONTHS)
                .map(s -> new WorkerPortalDto.Month(s.getId(), s.getTargetYearMonth(),
                        s.getShifts().stream().filter(x -> x.getStatus() == Shift.Status.NORMAL)
                                .map(ScheduleDto.ShiftBody::from).toList()))
                .toList();
        List<WorkerPortalDto.Change> changes = changeRepository
                .findTop30ByWorkerIdAndChangedAtAfterOrderByChangedAtDescIdDesc(worker.getId(), LocalDateTime.now().minusDays(CHANGE_DAYS))
                .stream().map(c -> new WorkerPortalDto.Change(c.getChangedAt().toString(), c.getKind(),
                        c.getWorkDate().toString(), c.getSummary())).toList();
        return new WorkerPortalDto.Schedules(names(store), storeService.partItems(store), months, changes,
                coverRequests.mine(worker), attendance.mine(worker));
    }

    /** 대타 요청: 본인 근무에만 낼 수 있다(CoverRequestService 가 확인). */
    @Transactional
    public CoverRequestDto.Mine requestCover(String code, String token, CoverRequestDto.CreateRequest request) {
        return coverRequests.create(worker(code, token), request);
    }

    @Transactional
    public void cancelCover(String code, String token, Long id) {
        coverRequests.cancel(worker(code, token), id);
    }

    /** 출근·퇴근: 확정된 본인 근무에만 누를 수 있다(AttendanceService 가 확인). */
    @Transactional
    public AttendanceDto.Mine clockIn(String code, String token, AttendanceDto.ClockRequest request) {
        return attendance.clockIn(worker(code, token), request.shiftId());
    }

    @Transactional
    public AttendanceDto.Mine clockOut(String code, String token, AttendanceDto.ClockRequest request) {
        return attendance.clockOut(worker(code, token), request.shiftId());
    }

    // ---- 내부 ----

    private Store store(String code) {
        return storeRepository.findByShareCode(code)
                .orElseThrow(() -> ApiException.notFound("링크가 올바르지 않습니다. 사장님께 새 링크를 받아 주세요."));
    }

    /** 토큰의 구성원이 이 링크의 매장 소속이고, 토큰을 받은 뒤로 PIN 과 링크 코드가 그대로일 때만 통과한다. */
    private Worker worker(String code, String token) {
        Store store = store(code);
        return jwtProvider.parseWorker(token == null ? "" : token)
                .filter(c -> codeMark(store.getShareCode()).equals(c.codeMark())) // 저장된 코드로 비교: 주소의 대소문자가 달라도 같다
                .flatMap(c -> workerRepository.findByIdAndStoreId(c.workerId(), store.getId())
                        .filter(w -> w.getRetiredAt() == null && w.getPinHash() != null && mark(w).equals(c.pinMark())))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "다시 들어와 주세요."));
    }

    private List<WorkerPortalDto.Name> names(Store store) {
        return workerRepository.findByStoreIdAndRetiredAtIsNullOrderById(store.getId()).stream()
                .map(w -> new WorkerPortalDto.Name(w.getId(), w.getName(), w.getPinHash() != null)).toList();
    }

    /** 링크 코드의 짧은 지문. 코드 자체는 토큰에 싣지 않는다. */
    private static String codeMark(String code) {
        return Integer.toHexString(code.hashCode());
    }

    private static String mark(Worker worker) {
        String hash = worker.getPinHash();
        return hash.substring(Math.max(0, hash.length() - PIN_MARK));
    }
}
