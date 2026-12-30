package io.elasticore.springboot3.bean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import microsoft.sql.DateTimeOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Every date and time a driver or Hibernate answers, read as every type a port's DTO declares. */
@DisplayName("A date or time column as the declared type")
class DateTimesTest {

    private static final LocalDateTime LOCAL = LocalDateTime.of(2026, 10, 3, 9, 30, 15);
    private static final ZonedDateTime ZONED = LOCAL.atZone(ZoneId.systemDefault());
    private static final Instant INSTANT = ZONED.toInstant();

    @Test
    @DisplayName("one moment, whatever the driver answers it as")
    void oneMoment() {
        // An offset that is not the system's: the date and time are the system's, as Timestamp gives them.
        OffsetDateTime elsewhere = INSTANT.atOffset(ZoneOffset.ofHours(-11));
        List<Object> answered = List.of(
                Timestamp.valueOf(LOCAL),
                LOCAL,
                elsewhere,
                elsewhere.toZonedDateTime(),
                INSTANT,
                Date.from(INSTANT),
                new DateTimeOffset(elsewhere));
        for (Object value : answered) {
            String from = value.getClass().getName();
            assertThat(PortRows.value(value, LocalDate.class)).as(from).isEqualTo(LOCAL.toLocalDate());
            assertThat(PortRows.value(value, LocalDateTime.class)).as(from).isEqualTo(LOCAL);
            assertThat(PortRows.value(value, LocalTime.class)).as(from).isEqualTo(LOCAL.toLocalTime());
            assertThat(PortRows.value(value, Instant.class)).as(from).isEqualTo(INSTANT);
            assertThat(PortRows.value(value, OffsetDateTime.class).toInstant())
                    .as(from)
                    .isEqualTo(INSTANT);
            assertThat(PortRows.value(value, ZonedDateTime.class).toInstant())
                    .as(from)
                    .isEqualTo(INSTANT);
            assertThat(PortRows.value(value, Date.class).getTime()).as(from).isEqualTo(INSTANT.toEpochMilli());
        }
    }

    @Test
    @DisplayName("a date is the start of its day")
    void aDate() {
        LocalDate day = LOCAL.toLocalDate();
        for (Object value : List.of(day, java.sql.Date.valueOf(day))) {
            assertThat(PortRows.value(value, LocalDate.class)).isEqualTo(day);
            assertThat(PortRows.value(value, LocalDateTime.class)).isEqualTo(day.atStartOfDay());
            assertThat(PortRows.value(value, Instant.class))
                    .isEqualTo(day.atStartOfDay(ZoneId.systemDefault()).toInstant());
        }
    }

    @Test
    @DisplayName("a time of day is no moment, and a number is no date")
    void whatIsNone() {
        assertThat(PortRows.value(Time.valueOf(LOCAL.toLocalTime()), LocalTime.class))
                .isEqualTo(LOCAL.toLocalTime());
        assertThatThrownBy(() -> PortRows.value(Time.valueOf(LOCAL.toLocalTime()), LocalDate.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PortRows.value(20261003, LocalDate.class))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PortRows.value(LOCAL, Integer.class)).isInstanceOf(IllegalArgumentException.class);
    }
}
