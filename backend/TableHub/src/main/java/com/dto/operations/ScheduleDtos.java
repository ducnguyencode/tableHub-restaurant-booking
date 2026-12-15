package com.dto.operations;

import com.services.operations.port.ReservationImpactPort;
import java.util.List;

import com.entities.OpeningHour;
import com.entities.SpecialSchedule;
import jakarta.validation.constraints.*;
import java.sql.Time;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Date;

public final class ScheduleDtos {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private ScheduleDtos() {}

    public record UpsertOpeningHourRequest(
        @NotNull
        @Min(value = 1, message = "dayOfWeek must be between 1 (Monday) and 7 (Sunday)")
        @Max(value = 7, message = "dayOfWeek must be between 1 (Monday) and 7 (Sunday)")
        Integer dayOfWeek,

        @NotBlank(message = "Shift name is required (e.g., Lunch Shift, Dinner Shift)")
        @Size(max = 100)
        String shiftName,

        @NotNull(message = "Opening time is required")
        LocalTime opensAt,

        @NotNull(message = "Closing time is required")
        LocalTime closesAt
    ) {}

    public record OpeningHourResponse(
        Long id,
        Long restaurantId,
        int dayOfWeek,
        String shiftName,
        LocalTime opensAt,
        LocalTime closesAt
    ) {
        public static OpeningHourResponse from(OpeningHour o) {
            return new OpeningHourResponse(
                o.getId(),
                o.getRestaurant() != null ? o.getRestaurant().getId() : null,
                o.getDayOfWeek(),
                o.getShiftName(),
                toLocalTime(o.getOpensAt()),
                toLocalTime(o.getClosesAt())
            );
        }
    }

    public record UpsertSpecialScheduleRequest(
        @NotNull(message = "Specific date is required")
        LocalDate specificDate,

        @NotNull Boolean isClosed,
        LocalTime opensAt,
        LocalTime closesAt,
        @NotNull Boolean forceDeposit,
        @Min(0) Long depositOverridePerGuest,
        @Size(max = 255) String note,
        // E05: true = cancel the future bookings on a closed date, refund deposits and notify guests
        Boolean cancelAffectedReservations
    ) {}

    public record ClosureImpactResponse(
        LocalDate specificDate,
        int reservationCount,
        long totalDeposit,
        List<ReservationImpactPort.ImpactedReservation> reservations
    ) {}

    public record SpecialScheduleResponse(
        Long id,
        Long restaurantId,
        LocalDate specificDate,
        boolean isClosed,
        LocalTime opensAt,
        LocalTime closesAt,
        boolean forceDeposit,
        Long depositOverridePerGuest,
        String note
    ) {
        public static SpecialScheduleResponse from(SpecialSchedule s) {
            return new SpecialScheduleResponse(
                s.getId(),
                s.getRestaurant() != null ? s.getRestaurant().getId() : null,
                toLocalDate(s.getSpecificDate()),
                s.isIsClosed(),
                toLocalTime(s.getOpensAt()),
                toLocalTime(s.getClosesAt()),
                s.isForceDeposit(),
                s.getDepositOverridePerGuest(),
                s.getNote()
            );
        }
    }

    public static LocalTime toLocalTime(Date date) {
        if (date == null) return null;
        if (date instanceof Time sqlTime) {
            return sqlTime.toLocalTime();
        }
        return date.toInstant().atZone(VN_ZONE).toLocalTime();
    }

    public static LocalDate toLocalDate(Date date) {
        if (date == null) return null;
        if (date instanceof java.sql.Date sqlDate) {
            return sqlDate.toLocalDate();
        }
        return date.toInstant().atZone(VN_ZONE).toLocalDate();
    }
}
