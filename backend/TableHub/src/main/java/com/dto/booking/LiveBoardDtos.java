package com.dto.booking;

import com.dto.booking.BookingDtos.AssignedTableSummary;
import com.dto.booking.BookingDtos.ReservationResponse;
import com.entities.Reservation;
import com.entities.ReservationTable;
import com.entities.WaitlistEntry;
import com.services.booking.BookingTime;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Request and response DTOs for Restaurant Live Board and in-day Reservation Operations (P2-T4).
 */
public final class LiveBoardDtos {

    private LiveBoardDtos() {
    }

    public record CreateWalkInRequest(
            @NotEmpty(message = "At least one table must be selected for walk-in")
            List<@NotNull(message = "Table ID must not be null") Long> tableIds,

            @NotNull(message = "Guest count is required")
            @Min(value = 1, message = "Guest count must be at least 1")
            Integer guestCount,

            @Size(max = 150, message = "Contact name must not exceed 150 characters")
            String contactName,

            @Size(max = 20, message = "Contact phone must not exceed 20 characters")
            String contactPhone,

            Long waitlistEntryId,

            @Size(max = 1000, message = "Note must not exceed 1000 characters")
            String note,

            @Size(max = 1000, message = "Internal staff note must not exceed 1000 characters")
            String internalStaffNote
    ) {
    }

    public record QrCheckInRequest(
            @NotBlank(message = "QR token is required")
            @Size(max = 255, message = "QR token must not exceed 255 characters")
            String qrToken
    ) {
    }

    public record ExtendReservationRequest(
            @Min(value = 15, message = "Extension must be at least 15 minutes")
            @Max(value = 240, message = "Extension cannot exceed 240 minutes at once")
            Integer extraMinutes,

            OffsetDateTime newEndsAt,

            @Size(max = 500, message = "Reason must not exceed 500 characters")
            String reason
    ) {
    }

    public record ReassignTablesRequest(
            @NotEmpty(message = "At least one target table must be selected")
            List<@NotNull(message = "Table ID must not be null") Long> tableIds,

            @Size(max = 500, message = "Reason must not exceed 500 characters")
            String reason
    ) {
    }

    public record ReasonRequest(
            @NotBlank(message = "Reason is required")
            @Size(max = 500, message = "Reason must not exceed 500 characters")
            String reason
    ) {
    }

    public record OptionalNoteRequest(
            @Size(max = 500, message = "Note must not exceed 500 characters")
            String note
    ) {
    }

    public record ConflictingReservationSummary(
            Long reservationId,
            String bookingCode,
            String contactName,
            int guestCount,
            OffsetDateTime startsAt,
            OffsetDateTime endsAt,
            String status
    ) {
        public static ConflictingReservationSummary from(Reservation r) {
            return new ConflictingReservationSummary(
                    r.getId(),
                    r.getBookingCode(),
                    r.getContactName(),
                    r.getGuestCount(),
                    BookingTime.toVnOffsetDateTime(r.getStartsAt()),
                    BookingTime.toVnOffsetDateTime(r.getEndsAt()),
                    r.getStatus()
            );
        }
    }

    public record ExtendReservationResponse(
            ReservationResponse reservation,
            boolean hasOverlapConflict,
            List<ConflictingReservationSummary> conflictingReservations
    ) {
    }

    public record WaitlistCandidateSummary(
            Long id,
            String queueNumber,
            String contactName,
            String contactPhone,
            int guestCount,
            String status,
            String note,
            OffsetDateTime createdAt,
            OffsetDateTime calledAt
    ) {
        public static WaitlistCandidateSummary from(WaitlistEntry entry) {
            return new WaitlistCandidateSummary(
                    entry.getId(),
                    entry.getQueueNumber(),
                    entry.getContactName(),
                    entry.getContactPhone(),
                    entry.getGuestCount(),
                    entry.getStatus(),
                    entry.getNote(),
                    BookingTime.toVnOffsetDateTime(entry.getCreatedAt()),
                    BookingTime.toVnOffsetDateTime(entry.getCalledAt())
            );
        }
    }

    public record CompleteReservationResponse(
            ReservationResponse reservation,
            int freedCapacity,
            List<WaitlistCandidateSummary> suggestedWaitlistCandidates
    ) {
    }

    public record LiveBoardTableItem(
            Long tableId,
            String tableCode,
            String areaName,
            int minPartySize,
            int capacity,
            boolean isCombinable,
            int posX,
            int posY,
            boolean isActive,
            String currentStatus,
            Long currentReservationId,
            String currentBookingCode,
            Integer currentGuestCount,
            OffsetDateTime currentEndsAt
    ) {
    }

    public record LiveBoardReservationItem(
            Long id,
            String bookingCode,
            String source,
            String contactName,
            String contactPhone,
            int guestCount,
            OffsetDateTime startsAt,
            OffsetDateTime endsAt,
            String status,
            long depositRequiredAmount,
            String note,
            String internalStaffNote,
            OffsetDateTime checkedInAt,
            OffsetDateTime completedAt,
            OffsetDateTime cancelledAt,
            String cancelReason,
            boolean overstay,
            boolean hasOverstayConflict,
            List<Long> conflictingCheckedInReservationIds,
            List<AssignedTableSummary> assignedTables
    ) {
        public static LiveBoardReservationItem from(
                Reservation reservation,
                List<ReservationTable> allocations,
                boolean overstay,
                List<Long> conflictingCheckedInIds
        ) {
            return new LiveBoardReservationItem(
                    reservation.getId(),
                    reservation.getBookingCode(),
                    reservation.getSource(),
                    reservation.getContactName(),
                    reservation.getContactPhone(),
                    reservation.getGuestCount(),
                    BookingTime.toVnOffsetDateTime(reservation.getStartsAt()),
                    BookingTime.toVnOffsetDateTime(reservation.getEndsAt()),
                    reservation.getStatus(),
                    reservation.getDepositRequiredAmount(),
                    reservation.getNote(),
                    reservation.getInternalStaffNote(),
                    BookingTime.toVnOffsetDateTime(reservation.getCheckedInAt()),
                    BookingTime.toVnOffsetDateTime(reservation.getCompletedAt()),
                    BookingTime.toVnOffsetDateTime(reservation.getCancelledAt()),
                    reservation.getCancelReason(),
                    overstay,
                    !conflictingCheckedInIds.isEmpty(),
                    conflictingCheckedInIds,
                    allocations.stream().map(AssignedTableSummary::from).toList()
            );
        }
    }

    public record LiveBoardSummary(
            int totalTables,
            int availableTables,
            int occupiedTables,
            int overstayTables,
            int totalReservations,
            int pendingApprovalCount,
            int confirmedCount,
            int checkedInCount,
            int completedCount,
            int waitingWaitlistCount
    ) {
    }

    public record LiveBoardResponse(
            Long restaurantId,
            String restaurantName,
            LocalDate date,
            OffsetDateTime generatedAt,
            LiveBoardSummary summary,
            List<LiveBoardTableItem> tables,
            List<LiveBoardReservationItem> reservations,
            List<WaitlistCandidateSummary> activeWaitlist
    ) {
    }
}
