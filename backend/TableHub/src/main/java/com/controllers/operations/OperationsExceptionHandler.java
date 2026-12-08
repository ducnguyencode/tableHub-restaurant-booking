package com.controllers.operations;

import com.services.operations.port.OperationsException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;

@RestControllerAdvice(basePackages = "com.controllers.operations")
public class OperationsExceptionHandler {

    @ExceptionHandler(OperationsException.class)
    public ResponseEntity<Map<String, Object>> handleOperationsException(OperationsException ex) {
        return ResponseEntity.status(ex.getStatus()).body(Map.of(
            "errorCode", ex.getErrorCode(),
            "message", ex.getMessage(),
            "timestamp", OffsetDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).toString()
        ));
    }
}
