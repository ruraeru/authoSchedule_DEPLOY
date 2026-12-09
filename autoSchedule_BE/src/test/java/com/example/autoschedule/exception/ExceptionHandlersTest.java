package com.example.autoschedule.exception;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;

import static org.assertj.core.api.Assertions.assertThat;

class ExceptionHandlersTest {

    private final MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/api/x");

    @SuppressWarnings("unused")
    void target(String body) {}

    @Test
    void apiExceptionKeepsStatusAndMessage() {
        ResponseEntity<String> r = new ApiExceptionHandler().handle(ApiException.conflict("충돌"), request);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(r.getBody()).isEqualTo("충돌");
    }

    @Test
    void optimisticLockIs409() {
        ResponseEntity<String> r = new ApiExceptionHandler()
                .handleStale(new ObjectOptimisticLockingFailureException(Object.class, 1L), request);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(r.getBody()).isEqualTo(ApiExceptionHandler.STALE_SCHEDULE);
    }

    @Test
    void unexpectedExceptionIs500PlainText() {
        ResponseEntity<String> r = new FallbackExceptionHandler().handle(new IllegalStateException("db down"), request);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(r.getBody()).isEqualTo("서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.");
    }

    @Test
    void springExceptionsKeepTheirStatus() {
        ResponseEntity<String> r = new FallbackExceptionHandler()
                .handle(new HttpRequestMethodNotSupportedException("DELETE"), request);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
    }

    @Test
    void validationReturnsFirstFieldError() throws Exception {
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Object(), "body");
        result.reject("x", "global"); // 전역 오류는 무시되어야 한다
        result.addError(new org.springframework.validation.FieldError("body", "name", "must not be blank"));
        var e = new MethodArgumentNotValidException(
                new MethodParameter(getClass().getDeclaredMethod("target", String.class), 0), result);
        ResponseEntity<String> r = new ValidationExceptionHandler().handleInvalid(e, request);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(r.getBody()).isEqualTo("입력값을 확인해 주세요. (name: must not be blank)");
    }
}
