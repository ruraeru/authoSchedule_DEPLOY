package com.example.autoschedule.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 요청 본문 검증 실패도 다른 오류와 같이 한글 일반 텍스트(400)로 돌려준다. */
@Order(Ordered.LOWEST_PRECEDENCE - 10)
@Slf4j
@RestControllerAdvice
public class ValidationExceptionHandler {

    static final String GENERIC = "입력값을 확인해 주세요.";

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<String> handleInvalid(MethodArgumentNotValidException e, HttpServletRequest request) {
        FieldError first = e.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        String message = first == null ? GENERIC : GENERIC + " (" + first.getField() + ": " + first.getDefaultMessage() + ")";
        return badRequest(message, request);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<String> handleUnreadable(Exception e, HttpServletRequest request) {
        return badRequest(GENERIC, request);
    }

    private static ResponseEntity<String> badRequest(String message, HttpServletRequest request) {
        log.warn("{} {} -> 400 {}", request.getMethod(), request.getRequestURI(), message);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).contentType(ApiExceptionHandler.TEXT_UTF8).body(message);
    }
}
