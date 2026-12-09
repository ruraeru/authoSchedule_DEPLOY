package com.example.autoschedule.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 예상하지 못한 예외는 500 한글 일반 텍스트로 돌려주고 스택 트레이스는 로그에만 남긴다. */
@Order(Ordered.LOWEST_PRECEDENCE)
@Slf4j
@RestControllerAdvice
public class FallbackExceptionHandler {

    static final String SERVER_ERROR = "서버 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.";

    @ExceptionHandler(Exception.class)
    public ResponseEntity<String> handle(Exception e, HttpServletRequest request) {
        // 404/405/415 같은 Spring 자체 예외는 본래 상태 코드를 유지한다.
        if (e instanceof ErrorResponse er && er.getStatusCode().is4xxClientError()) {
            log.warn("{} {} -> {} {}", request.getMethod(), request.getRequestURI(), er.getStatusCode().value(), e.getMessage());
            return ResponseEntity.status(er.getStatusCode()).contentType(ApiExceptionHandler.TEXT_UTF8)
                    .body(HttpStatus.valueOf(er.getStatusCode().value()).getReasonPhrase());
        }
        log.error("{} {} -> 500", request.getMethod(), request.getRequestURI(), e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).contentType(ApiExceptionHandler.TEXT_UTF8)
                .body(SERVER_ERROR);
    }
}
