package com.controllers.booking;

import com.dto.booking.BookingDtos.ReservationResponse;
import com.dto.booking.LiveBoardDtos.CompleteReservationResponse;
import com.dto.booking.LiveBoardDtos.CreateWalkInRequest;
import com.dto.booking.LiveBoardDtos.ExtendReservationRequest;
import com.dto.booking.LiveBoardDtos.ExtendReservationResponse;
import com.dto.booking.LiveBoardDtos.LiveBoardResponse;
import com.dto.booking.LiveBoardDtos.OptionalNoteRequest;
import com.dto.booking.LiveBoardDtos.QrCheckInRequest;
import com.dto.booking.LiveBoardDtos.ReasonRequest;
import com.dto.booking.LiveBoardDtos.ReassignTablesRequest;
import com.services.booking.LiveBoardService;
import com.services.booking.ReservationOperationsService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * In-day floor-plan live board and reservation coordination endpoints for OWNER and STAFF (P2-T4).
 */
@RestController
@RequestMapping("/api/v1/management/restaurants/{restaurantId}")
public class ManagementReservationController {

    private final LiveBoardService liveBoardService;
    private final ReservationOperationsService operationsService;

    public ManagementReservationController(
            LiveBoardService liveBoardService,
            ReservationOperationsService operationsService
    ) {
        this.liveBoardService = liveBoardService;
        this.operationsService = operationsService;
    }

    @GetMapping("/live-board")
    public ResponseEntity<LiveBoardResponse> getLiveBoard(
            @PathVariable Long restaurantId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return ResponseEntity.ok(liveBoardService.getLiveBoard(restaurantId, date));
    }

    @PostMapping("/reservations/walk-ins")
    public ResponseEntity<ReservationResponse> createWalkIn(
            @PathVariable Long restaurantId,
            @Valid @RequestBody CreateWalkInRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(operationsService.createWalkIn(restaurantId, request));
    }

    @PostMapping("/reservations/check-in-by-qr")
    public ResponseEntity<ReservationResponse> checkInByQr(
            @PathVariable Long restaurantId,
            @Valid @RequestBody QrCheckInRequest request
    ) {
        return ResponseEntity.ok(operationsService.checkInByQr(restaurantId, request));
    }

    @PostMapping("/reservations/{reservationId}/approve")
    public ResponseEntity<ReservationResponse> approve(
            @PathVariable Long restaurantId,
            @PathVariable Long reservationId,
            @Valid @RequestBody(required = false) OptionalNoteRequest request
    ) {
        String note = request != null ? request.note() : null;
        return ResponseEntity.ok(operationsService.approve(restaurantId, reservationId, note));
    }

    @PostMapping("/reservations/{reservationId}/reject")
    public ResponseEntity<ReservationResponse> reject(
            @PathVariable Long restaurantId,
            @PathVariable Long reservationId,
            @Valid @RequestBody ReasonRequest request
    ) {
        return ResponseEntity.ok(operationsService.reject(restaurantId, reservationId, request));
    }

    @PostMapping("/reservations/{reservationId}/check-in")
    public ResponseEntity<ReservationResponse> checkIn(
            @PathVariable Long restaurantId,
            @PathVariable Long reservationId,
            @Valid @RequestBody(required = false) OptionalNoteRequest request
    ) {
        String note = request != null ? request.note() : null;
        return ResponseEntity.ok(operationsService.checkIn(restaurantId, reservationId, note));
    }

    @PostMapping("/reservations/{reservationId}/extend")
    public ResponseEntity<ExtendReservationResponse> extend(
            @PathVariable Long restaurantId,
            @PathVariable Long reservationId,
            @Valid @RequestBody ExtendReservationRequest request
    ) {
        return ResponseEntity.ok(operationsService.extendReservation(restaurantId, reservationId, request));
    }

    @PostMapping("/reservations/{reservationId}/reassign-tables")
    public ResponseEntity<ReservationResponse> reassignTables(
            @PathVariable Long restaurantId,
            @PathVariable Long reservationId,
            @Valid @RequestBody ReassignTablesRequest request
    ) {
        return ResponseEntity.ok(operationsService.reassignTables(restaurantId, reservationId, request));
    }

    @PostMapping("/reservations/{reservationId}/complete")
    public ResponseEntity<CompleteReservationResponse> complete(
            @PathVariable Long restaurantId,
            @PathVariable Long reservationId,
            @Valid @RequestBody(required = false) OptionalNoteRequest request
    ) {
        String note = request != null ? request.note() : null;
        return ResponseEntity.ok(operationsService.completeReservation(restaurantId, reservationId, note));
    }

    @PostMapping("/reservations/{reservationId}/no-show")
    public ResponseEntity<ReservationResponse> markNoShow(
            @PathVariable Long restaurantId,
            @PathVariable Long reservationId,
            @Valid @RequestBody(required = false) OptionalNoteRequest request
    ) {
        String note = request != null ? request.note() : null;
        return ResponseEntity.ok(operationsService.markNoShow(restaurantId, reservationId, note));
    }

    @PostMapping("/reservations/{reservationId}/cancel")
    public ResponseEntity<ReservationResponse> cancelByRestaurant(
            @PathVariable Long restaurantId,
            @PathVariable Long reservationId,
            @Valid @RequestBody ReasonRequest request
    ) {
        return ResponseEntity.ok(operationsService.cancelByRestaurant(restaurantId, reservationId, request));
    }
}
