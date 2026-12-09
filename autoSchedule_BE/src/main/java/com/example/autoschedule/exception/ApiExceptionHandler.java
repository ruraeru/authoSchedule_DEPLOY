package com.example.autoschedule.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.nio.charset.StandardCharsets;

// 처리되지 않은 예외용 FallbackExceptionHandler 보다 먼저 검사되도록 순서를 앞당긴다.
@Order(Ordered.LOWEST_PRECEDENCE - 10)
@Slf4j
@RestControllerAdvice
public class ApiExceptionHandler {

    static final MediaType TEXT_UTF8 = new MediaType("text", "plain", StandardCharsets.UTF_8);

    public static final String STALE_SCHEDULE = "다른 곳에서 수정된 근무표입니다. 새로 고친 뒤 다시 시도해 주세요.";

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<String> handle(ApiException e, HttpServletRequest request) {
        log.warn("{} {} -> {} {}", request.getMethod(), request.getRequestURI(), e.getStatus().value(), e.getMessage());
        return ResponseEntity.status(e.getStatus()).contentType(TEXT_UTF8).body(e.getMessage());
    }

    /** 동시 저장으로 version 이 어긋난 경우(커밋 시점에 발생). */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<String> handleStale(ObjectOptimisticLockingFailureException e, HttpServletRequest request) {
        log.warn("{} {} -> 409 {}", request.getMethod(), request.getRequestURI(), e.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(TEXT_UTF8).body(STALE_SCHEDULE);
    }
}
