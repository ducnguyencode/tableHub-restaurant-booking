package com.common;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Date;

public final class AppTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private AppTime() {
    }

    public static OffsetDateTime toOffset(Date value) {
        return value == null ? null : value.toInstant().atZone(ZONE).toOffsetDateTime();
    }

    public static String nowIso() {
        return OffsetDateTime.now(ZONE).toString();
    }
}
