package com.example.autoschedule.auth;

import com.example.autoschedule.dto.UserDto;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** 로그인한 사용자의 계정 관리. 비밀번호 변경과 탈퇴는 현재 비밀번호를 다시 확인한다. */
@RestController
@RequestMapping("/api/account")
public class AccountController {

    private final AccountService accountService;
    private final AuthCookies cookies;

    public AccountController(AccountService accountService, AuthCookies cookies) {
        this.accountService = accountService;
        this.cookies = cookies;
    }

    /** 로그인·가입 응답과 같은 모양. 화면이 인증 여부(emailVerified)를 다시 읽는다. */
    @GetMapping
    public UserDto.Response me(@AuthenticationPrincipal Long userId) {
        return accountService.me(userId);
    }

    /** 인증 메일 다시 보내기. 이미 인증했으면 아무것도 하지 않고 204. */
    @PostMapping("/verification/resend")
    public ResponseEntity<Void> resendVerification(@AuthenticationPrincipal Long userId) {
        accountService.resendVerification(userId);
        return ResponseEntity.noContent().build();
    }

    /** 바꾼 뒤에는 쿠키를 지운다: 새 비밀번호로 다시 로그인한다. */
    @PutMapping("/password")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal Long userId,
                                               @Valid @RequestBody UserDto.PasswordChange request,
                                               HttpServletResponse response) {
        accountService.changePassword(userId, request.currentPassword(), request.newPassword());
        cookies.clear(response);
        return ResponseEntity.noContent().build();
    }

    /** 탈퇴 */
    @PostMapping("/delete")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Long userId, @Valid @RequestBody UserDto.DeleteRequest request,
                                       HttpServletResponse response) {
        accountService.delete(userId, request.password());
        cookies.clear(response);
        return ResponseEntity.noContent().build();
    }
}
