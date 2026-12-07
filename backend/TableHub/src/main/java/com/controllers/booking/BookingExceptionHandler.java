package com.controllers.booking;

import com.services.booking.BookingTime;
import com.services.booking.port.BookingException;
import jakarta.persistence.LockTimeoutException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice(basePackages = "com.controllers.booking")
public class BookingExceptionHandler {

    @ExceptionHandler(BookingException.class)
    public ResponseEntity<Map<String, Object>> handleBookingException(BookingException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("errorCode", ex.getErrorCode());
        body.put("message", ex.getMessage());
        if (!ex.getSuggestedSlots().isEmpty()) {
            body.put("suggestedSlots", ex.getSuggestedSlots());
        }
        body.put("timestamp", OffsetDateTime.now(BookingTime.VN_ZONE).toString());
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidationException(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError err : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(err.getField(), err.getDefaultMessage());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("errorCode", "VALIDATION_ERROR");
        body.put("message", "Request validation failed");
        body.put("errors", fieldErrors);
        body.put("timestamp", OffsetDateTime.now(BookingTime.VN_ZONE).toString());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler({
            PessimisticLockingFailureException.class,
            CannotAcquireLockException.class,
            LockTimeoutException.class
    })
    public ResponseEntity<Map<String, Object>> handleLockContention(Exception ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("errorCode", "TABLE_LOCK_CONTENTION");
        body.put("message", "High booking demand on this table right now. Please retry shortly.");
        body.put("timestamp", OffsetDateTime.now(BookingTime.VN_ZONE).toString());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }
}
