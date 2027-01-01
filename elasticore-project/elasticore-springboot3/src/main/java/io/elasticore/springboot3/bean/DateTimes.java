package io.elasticore.springboot3.bean;

import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;

/**
 * A date or time column as the type a field declares. What a driver answers for one column differs by database and by
 * Hibernate version - Oracle's DATE is a Timestamp, Hibernate 7 answers java.time where Hibernate 6 answers java.sql -
 * so every one is read as every other. One without a zone is taken in the system's, as Timestamp.toInstant() does.
 */
final class DateTimes {

    /** What SQL Server's driver answers for DATETIMEOFFSET, which the library does not compile against. */
    static final String SQL_SERVER = "microsoft.sql.DateTimeOffset";

    private DateTimes() {}

    /** The value as the type, or null when it is no date or time, or the type is none. */
    static Object as(Object value, Class<?> type) {
        if (value instanceof Time time) {
            return type == LocalTime.class ? time.toLocalTime() : null;
        }
        LocalDateTime local = local(value);
        Instant instant = value instanceof Timestamp timestamp ? timestamp.toInstant() : instant(value);
        ZoneId zone = ZoneId.systemDefault();
        if (local == null) {
            if (instant == null) return null;
            local = LocalDateTime.ofInstant(instant, zone);
        } else if (instant == null) {
            instant = local.atZone(zone).toInstant();
        }

        if (type == LocalDate.class) return local.toLocalDate();
        if (type == LocalDateTime.class) return local;
        if (type == LocalTime.class) return local.toLocalTime();
        if (type == Instant.class) return instant;
        if (type == OffsetDateTime.class) return instant.atZone(zone).toOffsetDateTime();
        if (type == ZonedDateTime.class) return instant.atZone(zone);
        if (type == Date.class) return Date.from(instant);
        return null;
    }

    /** The date and time of a value that has no zone. */
    private static LocalDateTime local(Object value) {
        if (value instanceof LocalDateTime time) return time;
        if (value instanceof LocalDate date) return date.atStartOfDay();
        if (value instanceof Timestamp timestamp) return timestamp.toLocalDateTime();
        if (value instanceof java.sql.Date date) return date.toLocalDate().atStartOfDay();
        return null;
    }

    /** The moment of a value that is one. */
    private static Instant instant(Object value) {
        if (value instanceof Instant instant) return instant;
        if (value instanceof OffsetDateTime time) return time.toInstant();
        if (value instanceof ZonedDateTime time) return time.toInstant();
        if (value.getClass().getName().equals(SQL_SERVER)) {
            try {
                return ((OffsetDateTime)
                                value.getClass().getMethod("getOffsetDateTime").invoke(value))
                        .toInstant();
            } catch (ReflectiveOperationException e) {
                return null;
            }
        }
        // Not java.sql.Date, whose toInstant() throws.
        return value.getClass() == Date.class ? ((Date) value).toInstant() : null;
    }
}
