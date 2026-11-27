package com.lixu.ceremony.common;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

public final class Times {
    private Times() {}

    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);

    public static String iso(LocalDateTime dt) {
        if (dt == null) return null;
        return ISO.format(dt.toInstant(ZoneOffset.UTC));
    }

    public static String iso(Instant dt) {
        return dt == null ? null : ISO.format(dt);
    }

    public static String minute(LocalDateTime dt) {
        return dt == null ? null : MINUTE.format(dt.toInstant(ZoneOffset.UTC));
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
