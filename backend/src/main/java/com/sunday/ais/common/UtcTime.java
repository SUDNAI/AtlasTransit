package com.sunday.ais.common;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

public final class UtcTime {
    private UtcTime() {
    }

    public static Instant parse(String text, String field) {
        try {
            OffsetDateTime parsed = OffsetDateTime.parse(text);
            if (!ZoneOffset.UTC.equals(parsed.getOffset())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, field + " must use UTC");
            }
            return parsed.toInstant();
        } catch (DateTimeParseException | NullPointerException ex) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    field + " must be a UTC ISO-8601 timestamp");
        }
    }

    public static void validateWindow(Instant start, Instant end, Duration maximum) {
        if (!end.isAfter(start)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "end must be after start");
        }
        if (Duration.between(start, end).compareTo(maximum) > 0) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "time window exceeds " + maximum.toHours() + " hours");
        }
    }

    public static OffsetDateTime databaseValue(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    public static Instant fromDatabase(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof java.util.Date date) {
            return date.toInstant();
        }
        throw new IllegalArgumentException("Unsupported database timestamp: " + value.getClass());
    }
}
