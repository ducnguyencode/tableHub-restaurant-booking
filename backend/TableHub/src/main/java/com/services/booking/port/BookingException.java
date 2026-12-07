package com.services.booking.port;

import org.springframework.http.HttpStatus;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;

/**
 * Domain exception for the Core Booking Engine (K3) with optional nearby slot suggestions.
 */
public class BookingException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;
    private final List<OffsetDateTime> suggestedSlots;

    public BookingException(HttpStatus status, String errorCode, String message) {
        this(status, errorCode, message, Collections.emptyList());
    }

    public BookingException(
            HttpStatus status,
            String errorCode,
            String message,
            List<OffsetDateTime> suggestedSlots
    ) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
        this.suggestedSlots = suggestedSlots == null ? Collections.emptyList() : List.copyOf(suggestedSlots);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public List<OffsetDateTime> getSuggestedSlots() {
        return suggestedSlots;
    }
}
