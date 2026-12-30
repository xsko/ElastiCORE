package io.elasticore.springboot3.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.springboot3.entity.grouped.GbStatus;
import jakarta.persistence.Tuple;
import jakarta.persistence.TupleElement;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.domain.PageImpl;

/** The rows of a repository's native query as the DTO it declares. */
@DisplayName("TupleMapper")
class TupleMapperTest {

    /** A row, by the names a DSL gives a DTO's fields. */
    public static class OrderRow {
        private Integer lineCount;
        private GbStatus status;
        private Plain plain;
        private LocalDate placedOn;
        private Instant sentAt;
        private LocalDateTime paidAt;
        private String note;

        public void setLineCount(Integer lineCount) {
            this.lineCount = lineCount;
        }

        public void setStatus(GbStatus status) {
            this.status = status;
        }

        public void setPlain(Plain plain) {
            this.plain = plain;
        }

        public void setPlacedOn(LocalDate placedOn) {
            this.placedOn = placedOn;
        }

        public void setSentAt(Instant sentAt) {
            this.sentAt = sentAt;
        }

        public void setPaidAt(LocalDateTime paidAt) {
            this.paidAt = paidAt;
        }

        public void setNote(String note) {
            this.note = note;
        }
    }

    /** An enum without a code. */
    public enum Plain {
        NEW,
        USED
    }

    private static Tuple tuple(Map<String, Object> columns) {
        Tuple tuple = Mockito.mock(Tuple.class);
        List<TupleElement<?>> elements = new ArrayList<>();
        columns.forEach((alias, value) -> {
            TupleElement<?> element = Mockito.mock(TupleElement.class);
            Mockito.when(element.getAlias()).thenReturn("none".equals(alias) ? null : alias);
            Mockito.doReturn(value).when(tuple).get(element);
            elements.add(element);
        });
        Mockito.when(tuple.getElements()).thenReturn(elements);
        return tuple;
    }

    private static OrderRow row(Object... namesAndValues) {
        Map<String, Object> columns = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2)
            columns.put((String) namesAndValues[i], namesAndValues[i + 1]);
        return TupleMapper.one(tuple(columns), OrderRow.class);
    }

    @Test
    @DisplayName("an enum is read by its stored code, or by its name without one")
    void anEnum() {
        assertThat(row("STATUS", "S").status).isEqualTo(GbStatus.SHIPPED);
        assertThat(row("status", GbStatus.PLACED).status).isEqualTo(GbStatus.PLACED);
        assertThat(row("status", null).status).isNull();
        assertThat(row("plain", "USED").plain).isEqualTo(Plain.USED);
        assertThat(row("plain", 1).plain).isEqualTo(Plain.USED);
        assertThat(row("plain", "").plain).isNull();
    }

    @Test
    @DisplayName("a date or time is read as a DBMS port reads it")
    void aDate() {
        LocalDateTime at = LocalDateTime.of(2026, 10, 3, 9, 30);
        Instant instant = at.atZone(ZoneId.systemDefault()).toInstant();
        OffsetDateTime offset = instant.atOffset(ZoneOffset.UTC);
        for (Object value : List.of(at, Timestamp.valueOf(at), offset)) {
            OrderRow row = row("placed_on", value, "SENT_AT", value, "paidAt", value);
            assertThat(row.placedOn).isEqualTo(at.toLocalDate());
            assertThat(row.sentAt).isEqualTo(instant);
            assertThat(row.paidAt).isEqualTo(at);
        }
        assertThat(row("placed_on", java.sql.Date.valueOf(at.toLocalDate())).placedOn)
                .isEqualTo(at.toLocalDate());
    }

    @Test
    @DisplayName("the rest is converted as Spring converts it, and a column nobody asks for is left")
    void theRest() {
        OrderRow row = row("line_count", 3L, "note", new BigDecimal("1.50"), "other", 1);
        assertThat(row.lineCount).isEqualTo(3);
        assertThat(row.note).isEqualTo("1.50");
        assertThatThrownBy(() -> row("none", 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no alias");
    }

    @Test
    @DisplayName("a list, a page and one row that may be missing")
    void listPageAndOptional() {
        Tuple one = tuple(Map.of("note", "a"));
        assertThat(TupleMapper.list(List.of(one), OrderRow.class))
                .extracting(r -> r.note)
                .containsExactly("a");
        assertThat(TupleMapper.list(null, OrderRow.class)).isEmpty();
        assertThat(TupleMapper.page(new PageImpl<>(List.of(one)), OrderRow.class)
                        .getTotalElements())
                .isEqualTo(1);
        assertThat(TupleMapper.optional(Optional.empty(), OrderRow.class)).isEmpty();
        assertThat(TupleMapper.<OrderRow>one(null, OrderRow.class)).isNull();
    }
}
