package com.dto.operations;

import com.entities.WaitlistEntry;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Date;

public final class WaitlistDtos {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private WaitlistDtos() {}

    public record CreateWaitlistRequest(
        @NotBlank(message = "Contact name is required for waitlist")
        @Size(max = 150)
        String contactName,

        @NotBlank(message = "Contact phone is required for waitlist")
        @Size(max = 20)
        String contactPhone,

        @NotNull
        @Min(value = 1, message = "Guest count must be >= 1")
        Integer guestCount,

        @Size(max = 255)
        String note
    ) {}

    public record SeatWaitlistRequest(
        @NotNull(message = "Seated WALK_IN reservation ID is required")
        Long seatedReservationId
    ) {}

    public record WaitlistResponse(
        Long id,
        Long restaurantId,
        String queueNumber,
        String contactName,
        String contactPhone,
        int guestCount,
        String status,
        Long seatedReservationId,
        String note,
        OffsetDateTime createdAt,
        OffsetDateTime calledAt,
        OffsetDateTime seatedAt
    ) {
        public static WaitlistResponse from(WaitlistEntry w) {
            return new WaitlistResponse(
                w.getId(),
                w.getRestaurant() != null ? w.getRestaurant().getId() : null,
                w.getQueueNumber(),
                w.getContactName(),
                w.getContactPhone(),
                w.getGuestCount(),
                w.getStatus(),
                w.getReservation() != null ? w.getReservation().getId() : null,
                w.getNote(),
                toOffsetDateTime(w.getCreatedAt()),
                toOffsetDateTime(w.getCalledAt()),
                toOffsetDateTime(w.getSeatedAt())
            );
        }
    }

    private static OffsetDateTime toOffsetDateTime(Date date) {
        return date == null ? null : date.toInstant().atZone(VN_ZONE).toOffsetDateTime();
    }
}
