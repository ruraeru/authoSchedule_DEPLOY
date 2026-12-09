package com.example.autoschedule.auth;

import com.example.autoschedule.dto.UserDto;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** 로그인한 사용자의 계정 관리. 둘 다 현재 비밀번호를 다시 확인한다. */
@RestController
@RequestMapping("/api/account")
public class AccountController {

    private final AccountService accountService;
    private final AuthCookies cookies;

    public AccountController(AccountService accountService, AuthCookies cookies) {
        this.accountService = accountService;
        this.cookies = cookies;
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
