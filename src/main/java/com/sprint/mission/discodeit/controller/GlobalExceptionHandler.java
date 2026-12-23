package com.sprint.mission.discodeit.controller;

import com.sprint.mission.discodeit.dto.ErrorResponse;
import com.sprint.mission.discodeit.exception.DiscodeitException;
import com.sprint.mission.discodeit.exception.ErrorCode;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.NoSuchElementException;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(DiscodeitException.class)
    public ResponseEntity<ErrorResponse> handleCustom(DiscodeitException e, HttpServletRequest request) {
        if (e.getErrorCode().getStatus().is5xxServerError()) {
            log.error("서버 예외: method={}, uri={}, code={}, details={}", request.getMethod(),
                    request.getRequestURI(), e.getErrorCode(), e.getDetails(), e);
        } else {
            log.warn("비즈니스 예외: method={}, uri={}, code={}, details={}", request.getMethod(),
                    request.getRequestURI(), e.getErrorCode(), e.getDetails());
        }
        return error(e.getErrorCode(), e.getDetails(), e);
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(
            NoSuchElementException e, HttpServletRequest request) {
        log.warn("리소스를 찾을 수 없음: method={}, uri={}, reason={}", request.getMethod(), request.getRequestURI(), e.getMessage());
        return error(ErrorCode.RESOURCE_NOT_FOUND, e);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleBadRequest(
            IllegalArgumentException e, HttpServletRequest request) {
        log.warn("잘못된 요청: method={}, uri={}, reason={}", request.getMethod(), request.getRequestURI(), e.getMessage());
        return error(ErrorCode.INVALID_REQUEST, e);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleUniqueConflict(
            DataIntegrityViolationException e, HttpServletRequest request
    ) {
        log.warn("DB 제약 조건 위반: method={}, uri={}", request.getMethod(), request.getRequestURI());
        return error(ErrorCode.DATA_CONFLICT, e);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleConflict(
            IllegalStateException e, HttpServletRequest request) {
        log.warn("요청 충돌: method={}, uri={}, reason={}", request.getMethod(), request.getRequestURI(), e.getMessage());
        return error(ErrorCode.DATA_CONFLICT, e);
    }

    @ExceptionHandler({IOException.class, UncheckedIOException.class})
    public ResponseEntity<ErrorResponse> handleFileError(
            Exception e, HttpServletRequest request) {
        log.error("파일 처리 실패: method={}, uri={}", request.getMethod(), request.getRequestURI(), e);
        return error(ErrorCode.FILE_STORAGE_ERROR, e);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleExceptionError(
            Exception e, HttpServletRequest request
    ) {
        log.error("알 수 없는 오류 발생: method={}, uri={}",request.getMethod(), request.getRequestURI(), e);
        return error(ErrorCode.INTERNAL_SERVER_ERROR, e);
    }

    private ResponseEntity<ErrorResponse> error(ErrorCode errorCode, Exception e) {
        return error(errorCode, Map.of(), e);
    }

    private ResponseEntity<ErrorResponse> error(ErrorCode errorCode, Map<String, Object> details, Exception e) {
        return ResponseEntity.status(errorCode.getStatus())
                .body(ErrorResponse.of(errorCode, errorCode.getMessage(), details, e));
    }
}
