package com.controllers.booking;

import com.dto.booking.BookingDtos.CancelReservationRequest;
import com.dto.booking.BookingDtos.CancelReservationResponse;
import com.dto.booking.BookingDtos.CreateReservationRequest;
import com.dto.booking.BookingDtos.ReservationResponse;
import com.dto.booking.BookingDtos.ReservationSummaryResponse;
import com.dto.booking.BookingDtos.UpdateReservationRequest;
import com.services.booking.OnlineBookingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class ReservationController {

    private final OnlineBookingService onlineBookingService;

    public ReservationController(OnlineBookingService onlineBookingService) {
        this.onlineBookingService = onlineBookingService;
    }

    @PostMapping("/reservations")
    public ResponseEntity<ReservationResponse> createOnlineReservation(
            @Valid @RequestBody CreateReservationRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(onlineBookingService.createOnlineReservation(request));
    }

    @GetMapping("/me/reservations")
    public ResponseEntity<List<ReservationSummaryResponse>> listMyReservations() {
        return ResponseEntity.ok(onlineBookingService.listMyReservations());
    }

    @GetMapping("/me/reservations/{reservationId}")
    public ResponseEntity<ReservationResponse> getMyReservation(@PathVariable Long reservationId) {
        return ResponseEntity.ok(onlineBookingService.getMyReservation(reservationId));
    }

    @PatchMapping("/reservations/{reservationId}")
    public ResponseEntity<ReservationResponse> updateMyReservation(
            @PathVariable Long reservationId,
            @Valid @RequestBody UpdateReservationRequest request
    ) {
        return ResponseEntity.ok(onlineBookingService.updateMyReservation(reservationId, request));
    }

    @PostMapping("/reservations/{reservationId}/cancel")
    public ResponseEntity<CancelReservationResponse> cancelMyReservation(
            @PathVariable Long reservationId,
            @Valid @RequestBody(required = false) CancelReservationRequest request
    ) {
        return ResponseEntity.ok(onlineBookingService.cancelMyReservation(reservationId, request));
    }
}
