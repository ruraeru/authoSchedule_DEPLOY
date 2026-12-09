package com.example.autoschedule.auth;

import com.example.autoschedule.auth.AuthService.LoginResult;
import com.example.autoschedule.auth.LoginThrottle.Kind;
import com.example.autoschedule.dto.UserDto;
import com.example.autoschedule.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** IP 는 request.getRemoteAddr() 를 쓴다(server.forward-headers-strategy=native 가 신뢰하는 프록시의 X-Forwarded-For 를 반영). */
@Slf4j
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AccountService accountService;
    private final AuthCookies cookies;
    private final LoginThrottle throttle;

    public AuthController(AuthService authService, AccountService accountService, AuthCookies cookies, LoginThrottle throttle) {
        this.authService = authService;
        this.accountService = accountService;
        this.cookies = cookies;
        this.throttle = throttle;
    }

    /** 가입하면 바로 로그인된 상태가 된다(토큰은 쿠키). 성공·실패와 관계없이 시도마다 IP 횟수에 센다. */
    @PostMapping("/signup")
    public ResponseEntity<UserDto.Response> signup(@Valid @RequestBody UserDto.SignupRequest request,
                                                   HttpServletRequest http, HttpServletResponse response) {
        String ip = http.getRemoteAddr();
        checkIp(Kind.SIGNUP, ip, mask(request.getEmail()));
        throttle.recordIpFailure(Kind.SIGNUP, ip);
        LoginResult result;
        try {
            result = authService.signup(request);
        } catch (ApiException e) {
            log.info("signup rejected: ip={} email={} status={}", ip, mask(request.getEmail()), e.getStatus().value());
            throw e;
        }
        log.info("signup ok: ip={} email={}", ip, mask(request.getEmail()));
        cookies.add(response, result.tokens());
        return ResponseEntity.status(HttpStatus.CREATED).body(result.user());
    }

    @PostMapping("/login")
    public UserDto.Response login(@Valid @RequestBody UserDto.LoginRequest request, HttpServletRequest http,
                                  HttpServletResponse response) {
        String ip = http.getRemoteAddr();
        checkIp(Kind.LOGIN, ip, mask(request.getEmail()));
        LoginResult result;
        try {
            result = authService.login(request);
        } catch (AuthException e) {
            throttle.recordIpFailure(Kind.LOGIN, ip);
            log.warn("login failed: ip={} email={}", ip, mask(request.getEmail()));
            throw e;
        } catch (ApiException e) {
            log.warn("login blocked: ip={} email={} status={}", ip, mask(request.getEmail()), e.getStatus().value());
            throw e;
        }
        cookies.add(response, result.tokens());
        return result.user();
    }

    /** 리프레시 쿠키로 토큰을 다시 발급한다(쿠키 교체). */
    @PostMapping("/refresh")
    public ResponseEntity<Void> refresh(@CookieValue(name = AuthCookies.REFRESH, required = false) String refreshToken,
                                        HttpServletRequest http, HttpServletResponse response) {
        String ip = http.getRemoteAddr();
        checkIp(Kind.REFRESH, ip, "-");
        try {
            if (refreshToken == null) {
                throw new AuthException("다시 로그인해 주세요.");
            }
            cookies.add(response, authService.refresh(refreshToken));
        } catch (AuthException e) {
            throttle.recordIpFailure(Kind.REFRESH, ip);
            log.warn("refresh rejected: ip={}", ip);
            throw e;
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@CookieValue(name = AuthCookies.REFRESH, required = false) String refreshToken,
                                       HttpServletResponse response) {
        if (refreshToken != null) {
            authService.logout(refreshToken);
        }
        cookies.clear(response);
        return ResponseEntity.noContent().build();
    }

    /** 가입 여부가 드러나지 않게, 없는 이메일에도 같은 응답(204)을 준다. */
    @PostMapping("/password-reset")
    public ResponseEntity<Void> requestReset(@Valid @RequestBody UserDto.ResetRequest request, HttpServletRequest http) {
        String ip = http.getRemoteAddr();
        checkIp(Kind.RESET, ip, mask(request.email()));
        throttle.recordIpFailure(Kind.RESET, ip);
        accountService.requestReset(request.email());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password-reset/confirm")
    public ResponseEntity<Void> confirmReset(@Valid @RequestBody UserDto.ResetConfirm request, HttpServletRequest http) {
        String ip = http.getRemoteAddr();
        checkIp(Kind.RESET, ip, "-");
        try {
            accountService.confirmReset(request.token(), request.password());
        } catch (ApiException e) {
            throttle.recordIpFailure(Kind.RESET, ip);
            throw e;
        }
        return ResponseEntity.noContent().build();
    }

    /** 메일의 인증 링크가 여는 화면이 부른다. 로그인 없이 토큰만으로 인증한다. */
    @PostMapping("/verify-email")
    public ResponseEntity<Void> verifyEmail(@Valid @RequestBody UserDto.VerifyEmail request, HttpServletRequest http) {
        String ip = http.getRemoteAddr();
        checkIp(Kind.VERIFY, ip, "-");
        try {
            accountService.verifyEmail(request.token());
        } catch (ApiException e) {
            throttle.recordIpFailure(Kind.VERIFY, ip);
            throw e;
        }
        return ResponseEntity.noContent().build();
    }

    private void checkIp(Kind kind, String ip, String maskedEmail) {
        try {
            throttle.checkIp(kind, ip);
        } catch (ApiException e) {
            log.warn("{} throttled by ip: ip={} email={}", kind, ip, maskedEmail);
            throw e;
        }
    }

    /** "alice@x.com" -> "a***@x.com". 로그에 이메일 전체를 남기지 않는다. */
    static String mask(String email) {
        if (email == null) return "***";
        int at = email.indexOf('@');
        if (at < 1) return "***";
        return email.charAt(0) + "***" + email.substring(at);
    }
}
