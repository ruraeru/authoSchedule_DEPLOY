package com.example.autoschedule.controller;

import com.example.autoschedule.dto.AttendanceDto;
import com.example.autoschedule.service.AttendanceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 사장님 쪽 출퇴근 기록: 내 매장의 기록을 보고 고친다. 알바생 쪽(출근·퇴근 누르기)은 WorkerPortalController. */
@RestController
@RequestMapping("/api/attendance")
@RequiredArgsConstructor
public class AttendanceController {

    private final AttendanceService attendance;

    /** 그 근무표(확정본)의 달: 오늘까지 근무마다 한 줄과 사람별 합계 */
    @GetMapping
    public AttendanceDto.Month month(@AuthenticationPrincipal Long userId, @RequestParam Long scheduleId) {
        return attendance.month(userId, scheduleId);
    }

    /** 대시보드: 오늘 근무의 출퇴근 상태 */
    @GetMapping("/today")
    public List<AttendanceDto.Row> today(@AuthenticationPrincipal Long userId) {
        return attendance.today(userId);
    }

    /** 시각을 넣거나 고친다(기록이 없던 근무에는 새로 만든다). */
    @PutMapping
    public AttendanceDto.Row save(@AuthenticationPrincipal Long userId, @Valid @RequestBody AttendanceDto.SaveRequest request) {
        try {
            return attendance.save(userId, request);
        } catch (DataIntegrityViolationException e) {
            // 같은 근무의 기록이 그 사이에 생겼다(유니크 키). 다시 하면 그 기록을 고친다
            return attendance.save(userId, request);
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Long userId, @PathVariable Long id) {
        attendance.delete(userId, id);
        return ResponseEntity.noContent().build();
    }
}
