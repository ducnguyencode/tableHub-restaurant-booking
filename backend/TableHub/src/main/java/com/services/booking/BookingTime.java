package com.services.booking;

import java.sql.Time;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;

/**
 * Timezone and temporal conversion utilities pinned to Asia/Ho_Chi_Minh (+07:00).
 */
public final class BookingTime {

    public static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private BookingTime() {
    }

    public static Date toDate(Instant instant) {
        return instant == null ? null : Date.from(instant);
    }

    public static Date toDate(OffsetDateTime offsetDateTime) {
        return offsetDateTime == null ? null : Date.from(offsetDateTime.toInstant());
    }

    public static Date toDate(ZonedDateTime zonedDateTime) {
        return zonedDateTime == null ? null : Date.from(zonedDateTime.toInstant());
    }

    public static OffsetDateTime toVnOffsetDateTime(Date date) {
        if (date == null) {
            return null;
        }
        return date.toInstant().atZone(VN_ZONE).toOffsetDateTime();
    }

    public static ZonedDateTime toVnZonedDateTime(OffsetDateTime offsetDateTime) {
        if (offsetDateTime == null) {
            return null;
        }
        return offsetDateTime.atZoneSameInstant(VN_ZONE);
    }

    public static ZonedDateTime toVnZonedDateTime(Date date) {
        if (date == null) {
            return null;
        }
        return date.toInstant().atZone(VN_ZONE);
    }

    public static LocalTime toLocalTime(Date date) {
        if (date == null) {
            return null;
        }
        if (date instanceof Time sqlTime) {
            return sqlTime.toLocalTime();
        }
        return date.toInstant().atZone(VN_ZONE).toLocalTime();
    }

    public static LocalDate toLocalDate(Date date) {
        if (date == null) {
            return null;
        }
        if (date instanceof java.sql.Date sqlDate) {
            return sqlDate.toLocalDate();
        }
        return date.toInstant().atZone(VN_ZONE).toLocalDate();
    }
}
