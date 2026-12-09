package com.example.autoschedule.controller;

import com.example.autoschedule.auth.AccountService;
import com.example.autoschedule.dto.StoreDto;
import com.example.autoschedule.dto.UserDto;
import com.example.autoschedule.service.StoreService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/stores")
public class StoreController {

    private final StoreService storeService;

    private final AccountService accountService;

    public StoreController(StoreService storeService, AccountService accountService) {
        this.storeService = storeService;
        this.accountService = accountService;
    }

    /** 내 매장 목록(만든 순서). X-Store-Id 와 무관하다. */
    @GetMapping
    public List<StoreDto.Summary> list(@AuthenticationPrincipal Long userId) {
        return storeService.list(userId);
    }

    /** 매장 추가(계정당 5개까지) */
    @PostMapping
    public StoreDto.Summary add(@AuthenticationPrincipal Long userId, @Valid @RequestBody StoreDto.CreateRequest request) {
        return storeService.add(userId, request.name().trim());
    }

    /** 매장 삭제: 탈퇴처럼 비밀번호를 다시 확인한다. 마지막 매장은 지울 수 없다. */
    @PostMapping("/{id}/delete")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Long userId, @PathVariable Long id,
                                       @Valid @RequestBody UserDto.DeleteRequest request) {
        accountService.deleteStore(userId, id, request.password());
        return ResponseEntity.noContent().build();
    }

    // 아래 /me 는 "이 요청의 매장"(CurrentStore: X-Store-Id 헤더, 없으면 첫 매장)이다.

    /** 매장이 없는 사용자에게는 기본 매장을 만들어 돌려준다. */
    @GetMapping("/me")
    public StoreDto.Response get(@AuthenticationPrincipal Long userId) {
        return storeService.get(userId);
    }

    /** 매장 설정 화면의 저장: 매장, 영업시간, 근무 파트, 필요 인원을 한 번에 저장한다. */
    @PutMapping("/me")
    public StoreDto.Response save(@AuthenticationPrincipal Long userId, @Valid @RequestBody StoreDto.Request request) {
        return storeService.save(userId, request);
    }

    /** 알바생 링크 새로 만들기. 예전 링크는 끊긴다. */
    @PostMapping("/me/share-code")
    public StoreDto.Response rotateShareCode(@AuthenticationPrincipal Long userId) {
        return storeService.rotateShareCode(userId);
    }
}
