package com.example.autoschedule.controller;

import com.example.autoschedule.dto.CoverRequestDto;
import com.example.autoschedule.service.CoverRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 사장님 쪽 대타 요청: 내 매장의 열린 요청을 보고 넘기거나 거절한다. 알바생 쪽은 WorkerPortalController. */
@RestController
@RequestMapping("/api/cover-requests")
@RequiredArgsConstructor
public class CoverRequestController {

    private final CoverRequestService coverRequests;

    @GetMapping
    public List<CoverRequestDto.Pending> pending(@AuthenticationPrincipal Long userId) {
        return coverRequests.pending(userId);
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<Void> approve(@AuthenticationPrincipal Long userId, @PathVariable Long id,
                                        @Valid @RequestBody CoverRequestDto.ApproveRequest request) {
        coverRequests.approve(userId, id, request.staffId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/decline")
    public ResponseEntity<Void> decline(@AuthenticationPrincipal Long userId, @PathVariable Long id) {
        coverRequests.decline(userId, id);
        return ResponseEntity.noContent().build();
    }
}
