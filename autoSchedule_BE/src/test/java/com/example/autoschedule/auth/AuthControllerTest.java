package com.example.autoschedule.auth;

import com.example.autoschedule.dto.UserDto;
import com.example.autoschedule.exception.ApiException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthControllerTest {

    static MockHttpServletRequest from(String ip) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRemoteAddr(ip);
        return r;
    }

    static UserDto.LoginRequest login(String email) {
        UserDto.LoginRequest req = new UserDto.LoginRequest();
        req.setEmail(email);
        req.setPassword("pw");
        return req;
    }

    @Test
    void failedLoginsFromOneIpEventuallyGet429WithoutTouchingService() {
        AuthService service = mock(AuthService.class);
        when(service.login(any())).thenThrow(new AuthException("x"));
        AuthController c = new AuthController(service, mock(AccountService.class), mock(AuthCookies.class), new LoginThrottle());

        for (int i = 0; i < 20; i++) {
            assertThatThrownBy(() -> c.login(login("a@x.com"), from("9.9.9.9"), new MockHttpServletResponse()))
                    .isInstanceOf(AuthException.class);
        }
        assertThatThrownBy(() -> c.login(login("a@x.com"), from("9.9.9.9"), new MockHttpServletResponse()))
                .isInstanceOf(ApiException.class).isNotInstanceOf(AuthException.class)
                .hasMessageContaining("너무 많습니다");
        verify(service, times(20)).login(any());
    }

    @Test
    void refreshFailuresAreLimitedPerIp() {
        AuthService service = mock(AuthService.class);
        when(service.refresh(any())).thenThrow(new AuthException("x"));
        AuthController c = new AuthController(service, mock(AccountService.class), mock(AuthCookies.class), new LoginThrottle());
        for (int i = 0; i < 20; i++) {
            assertThatThrownBy(() -> c.refresh("t", from("9.9.9.9"), new MockHttpServletResponse()))
                    .isInstanceOf(AuthException.class);
        }
        assertThatThrownBy(() -> c.refresh("t", from("9.9.9.9"), new MockHttpServletResponse()))
                .hasMessageContaining("너무 많습니다");
    }

    @Test
    void sixthSignupFromOneIpIsRejected() {
        AuthService service = mock(AuthService.class);
        when(service.signup(any())).thenReturn(new AuthService.LoginResult(null, null));
        AuthController c = new AuthController(service, mock(AccountService.class), mock(AuthCookies.class), new LoginThrottle());
        UserDto.SignupRequest req = new UserDto.SignupRequest();
        req.setEmail("a@x.com");
        for (int i = 0; i < 5; i++) c.signup(req, from("9.9.9.9"), new MockHttpServletResponse());
        assertThatThrownBy(() -> c.signup(req, from("9.9.9.9"), new MockHttpServletResponse()))
                .hasMessageContaining("너무 많습니다");
        c.signup(req, from("8.8.8.8"), new MockHttpServletResponse());
    }

    @Test
    void masksEmail() {
        assertThat(AuthController.mask("alice@example.com")).isEqualTo("a***@example.com");
        assertThat(AuthController.mask("a")).isEqualTo("***");
        assertThat(AuthController.mask(null)).isEqualTo("***");
    }

    @Test
    void emailValidationRejectsNonAsciiTooLongAndMalformed() {
        Validator v = Validation.buildDefaultValidatorFactory().getValidator();
        assertThat(v.validate(login("a@x.com"))).isEmpty();
        assertThat(v.validate(login("jóse@x.com"))).isNotEmpty();
        assertThat(v.validate(login("not-an-email"))).isNotEmpty();
        assertThat(v.validate(login("a".repeat(100) + "@x.com"))).isNotEmpty();
    }
}
