package com.example.autoschedule.controller;

import com.example.autoschedule.dto.AttendanceDto;
import com.example.autoschedule.dto.CoverRequestDto;
import com.example.autoschedule.dto.WorkerPortalDto;
import com.example.autoschedule.service.WorkerPortalService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 알바생 링크. 로그인 없이 열리고(SecurityConfig), 본인 확인은 Authorization: Bearer {알바생 토큰} 으로 한다. */
@RestController
@RequestMapping("/api/public/s/{code}")
public class WorkerPortalController {

    private static final String BEARER = "Bearer ";

    private final WorkerPortalService portal;

    public WorkerPortalController(WorkerPortalService portal) {
        this.portal = portal;
    }

    @GetMapping
    public WorkerPortalDto.Entry entry(@PathVariable String code) {
        return portal.entry(code);
    }

    @PostMapping("/login")
    public WorkerPortalDto.Session login(@PathVariable String code, @Valid @RequestBody WorkerPortalDto.LoginRequest request,
                                         HttpServletRequest http) {
        return portal.login(code, request, http.getRemoteAddr());
    }

    @GetMapping("/me")
    public WorkerPortalDto.Me me(@PathVariable String code,
                                 @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
        return portal.me(code, token(auth));
    }

    @PutMapping("/me/availability")
    public WorkerPortalDto.Me submit(@PathVariable String code,
                                     @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth,
                                     @Valid @RequestBody WorkerPortalDto.AvailabilityRequest request) {
        return portal.submit(code, token(auth), request);
    }

    @DeleteMapping("/me/availability/{month}")
    public WorkerPortalDto.Me removeMonth(@PathVariable String code, @PathVariable String month,
                                          @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
        return portal.removeMonth(code, token(auth), month);
    }

    @GetMapping("/schedules")
    public WorkerPortalDto.Schedules schedules(@PathVariable String code,
                                               @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
        return portal.schedules(code, token(auth));
    }

    @GetMapping("/me/payslips")
    public WorkerPortalDto.PayslipMonths payslipMonths(@PathVariable String code,
                                                       @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
        return portal.payslipMonths(code, token(auth));
    }

    @GetMapping("/me/payslips/{month}")
    public WorkerPortalDto.Payslip payslip(@PathVariable String code, @PathVariable String month,
                                           @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
        return portal.payslip(code, token(auth), month);
    }

    @PostMapping("/cover-requests")
    public CoverRequestDto.Mine requestCover(@PathVariable String code,
                                             @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth,
                                             @Valid @RequestBody CoverRequestDto.CreateRequest request) {
        return portal.requestCover(code, token(auth), request);
    }

    @DeleteMapping("/cover-requests/{id}")
    public ResponseEntity<Void> cancelCover(@PathVariable String code, @PathVariable Long id,
                                            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
        portal.cancelCover(code, token(auth), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/attendance/clock-in")
    public AttendanceDto.Mine clockIn(@PathVariable String code,
                                      @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth,
                                      @Valid @RequestBody AttendanceDto.ClockRequest request) {
        try {
            return portal.clockIn(code, token(auth), request);
        } catch (DataIntegrityViolationException e) {
            // 동시에 두 번 눌러 유니크 키에 걸렸다. 다시 부르면 먼저 생긴 기록을 돌려준다
            return portal.clockIn(code, token(auth), request);
        }
    }

    @PostMapping("/attendance/clock-out")
    public AttendanceDto.Mine clockOut(@PathVariable String code,
                                       @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth,
                                       @Valid @RequestBody AttendanceDto.ClockRequest request) {
        return portal.clockOut(code, token(auth), request);
    }

    private static String token(String header) {
        return header != null && header.startsWith(BEARER) ? header.substring(BEARER.length()) : null;
    }
}
