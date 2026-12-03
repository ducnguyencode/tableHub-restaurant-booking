package com.controllers.auth;

import com.common.AppTime;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.LinkedHashMap;
import java.util.Map;

// Only for the auth and me controllers, so the validation errors of other modules are left as they are.
@RestControllerAdvice(basePackages = {"com.controllers.auth", "com.controllers.me"})
public class AuthExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
            .forEach(f -> fields.putIfAbsent(f.getField(), f.getDefaultMessage()));
        return ResponseEntity.badRequest().body(Map.of(
            "errorCode", "VALIDATION_FAILED",
            "message", "Validation failed",
            "errors", fields,
            "timestamp", AppTime.nowIso()
        ));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadable(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest().body(Map.of(
            "errorCode", "INVALID_BODY",
            "message", "Request body is missing or not valid JSON",
            "timestamp", AppTime.nowIso()
        ));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.badRequest().body(Map.of(
            "errorCode", "INVALID_PARAMETER",
            "message", "Invalid value for parameter '" + ex.getName() + "'",
            "timestamp", AppTime.nowIso()
        ));
    }
}
