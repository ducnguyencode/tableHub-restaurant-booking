package com.dto.booking;

import com.entities.DiningTable;
import com.entities.Promotion;
import com.entities.Reservation;
import com.entities.ReservationTable;
import com.services.booking.BookingTime;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Request and response DTOs for availability queries and online reservations (K3).
 */
public final class BookingDtos {

    private BookingDtos() {
    }

    public record ApplicablePromotionSummary(
            Long id,
            String title,
            String promoType,
            long discountValue,
            Integer minGuests
    ) {
        public static ApplicablePromotionSummary from(Promotion promotion) {
            return new ApplicablePromotionSummary(
                    promotion.getId(),
                    promotion.getTitle(),
                    promotion.getPromoType(),
                    promotion.getDiscountValue(),
                    promotion.getMinGuests()
            );
        }
    }

    public record SlotAvailability(
            OffsetDateTime startsAt,
            boolean available,
            String unavailableReason,
            boolean depositRequired,
            long estimatedDepositAmount,
            String effectiveConfirmationMode,
            List<ApplicablePromotionSummary> applicablePromotions
    ) {
    }

    public record AvailabilityResponse(
            Long restaurantId,
            String restaurantName,
            LocalDate date,
            int guestCount,
            int slotStepMinutes,
            boolean showTurnLimitNote,
            String turnLimitNote,
            boolean isClosed,
            String scheduleNote,
            boolean forceDepositOnDate,
            List<SlotAvailability> slots
    ) {
    }

    public record CreateReservationRequest(
            @NotNull(message = "Restaurant ID is required")
            Long restaurantId,

            @NotNull(message = "Reservation start time is required")
            OffsetDateTime startsAt,

            @NotNull(message = "Guest count is required")
            @Min(value = 1, message = "Guest count must be at least 1")
            Integer guestCount,

            @NotBlank(message = "Contact name is required for online reservations")
            @Size(max = 150, message = "Contact name must not exceed 150 characters")
            String contactName,

            @NotBlank(message = "Contact phone is required for online reservations")
            @Size(max = 20, message = "Contact phone must not exceed 20 characters")
            String contactPhone,

            Long promotionId,

            @Size(max = 1000, message = "Note must not exceed 1000 characters")
            String note
    ) {
    }

    public record AssignedTableSummary(
            Long tableId,
            String tableCode,
            String areaName,
            int capacity
    ) {
        public static AssignedTableSummary from(ReservationTable rt) {
            DiningTable table = rt.getDiningTable();
            return new AssignedTableSummary(
                    table.getId(),
                    table.getTableCode(),
                    table.getAreaName(),
                    table.getCapacity()
            );
        }
    }

    public record ReservationResponse(
            Long id,
            String bookingCode,
            String qrToken,
            Long restaurantId,
            String restaurantName,
            Long customerId,
            Long promotionId,
            String source,
            String contactName,
            String contactPhone,
            int guestCount,
            OffsetDateTime startsAt,
            OffsetDateTime endsAt,
            boolean showTurnLimitNote,
            String turnLimitNote,
            String status,
            long depositRequiredAmount,
            OffsetDateTime paymentExpiresAt,
            OffsetDateTime approvalExpiresAt,
            long preorderTotalEstimate,
            String note,
            List<AssignedTableSummary> assignedTables,
            OffsetDateTime createdAt
    ) {
        public static ReservationResponse from(
                Reservation reservation,
                List<ReservationTable> assignedTables,
                boolean exposeQrToken
        ) {
            boolean showNote = reservation.getRestaurant() != null
                    && reservation.getRestaurant().isShowTurnLimitNote();
            String turnNote = showNote
                    ? "Dining duration is limited to " + reservation.getRestaurant().getEstimatedTurnMinutes() + " minutes."
                    : null;
            String visibleQrToken = (exposeQrToken && "CONFIRMED".equalsIgnoreCase(reservation.getStatus()))
                    ? reservation.getQrToken()
                    : null;

            return new ReservationResponse(
                    reservation.getId(),
                    reservation.getBookingCode(),
                    visibleQrToken,
                    reservation.getRestaurant() != null ? reservation.getRestaurant().getId() : null,
                    reservation.getRestaurant() != null ? reservation.getRestaurant().getName() : null,
                    reservation.getUser() != null ? reservation.getUser().getId() : null,
                    reservation.getPromotion() != null ? reservation.getPromotion().getId() : null,
                    reservation.getSource(),
                    reservation.getContactName(),
                    reservation.getContactPhone(),
                    reservation.getGuestCount(),
                    BookingTime.toVnOffsetDateTime(reservation.getStartsAt()),
                    BookingTime.toVnOffsetDateTime(reservation.getEndsAt()),
                    showNote,
                    turnNote,
                    reservation.getStatus(),
                    reservation.getDepositRequiredAmount(),
                    BookingTime.toVnOffsetDateTime(reservation.getPaymentExpiresAt()),
                    BookingTime.toVnOffsetDateTime(reservation.getApprovalExpiresAt()),
                    reservation.getPreorderTotalEstimate(),
                    reservation.getNote(),
                    assignedTables.stream().map(AssignedTableSummary::from).toList(),
                    BookingTime.toVnOffsetDateTime(reservation.getCreatedAt())
            );
        }
    }

    public record ReservationSummaryResponse(
            Long id,
            String bookingCode,
            Long restaurantId,
            String restaurantName,
            int guestCount,
            OffsetDateTime startsAt,
            String status,
            long depositRequiredAmount,
            OffsetDateTime paymentExpiresAt,
            OffsetDateTime createdAt
    ) {
        public static ReservationSummaryResponse from(Reservation reservation) {
            return new ReservationSummaryResponse(
                    reservation.getId(),
                    reservation.getBookingCode(),
                    reservation.getRestaurant() != null ? reservation.getRestaurant().getId() : null,
                    reservation.getRestaurant() != null ? reservation.getRestaurant().getName() : null,
                    reservation.getGuestCount(),
                    BookingTime.toVnOffsetDateTime(reservation.getStartsAt()),
                    reservation.getStatus(),
                    reservation.getDepositRequiredAmount(),
                    BookingTime.toVnOffsetDateTime(reservation.getPaymentExpiresAt()),
                    BookingTime.toVnOffsetDateTime(reservation.getCreatedAt())
            );
        }
    }
}
