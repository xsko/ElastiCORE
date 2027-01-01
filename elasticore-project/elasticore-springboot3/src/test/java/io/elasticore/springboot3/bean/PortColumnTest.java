package io.elasticore.springboot3.bean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Clob;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A column of a port's row, where the driver answers a class of its own. */
class PortColumnTest {

    @Test
    @DisplayName("Oracle's moments are read as a timestamp, each kind of them")
    void aMomentOfOracles() throws Exception {
        Timestamp at = Timestamp.valueOf("2026-10-03 14:05:06");
        for (Object answered : List.of(new oracle.sql.TIMESTAMP(), new oracle.sql.TIMESTAMPLTZ())) {
            ResultSet rs = mock(ResultSet.class);
            when(rs.getObject(2)).thenReturn(answered);
            when(rs.getTimestamp(2)).thenReturn(at);
            assertThat(PortRows.column(rs, 2)).as(answered.getClass().getName()).isEqualTo(at);
        }
    }

    @Test
    @DisplayName("any other value is the driver's, and a NULL is null")
    void anyOther() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject(1)).thenReturn(7L);
        assertThat(PortRows.column(rs, 1)).isEqualTo(7L);
        assertThat(PortRows.column(rs, 2)).isNull();
    }

    @Test
    @DisplayName("a map of a row holds a long text, not the driver's locator of it")
    void aMapHoldsTheText() throws Exception {
        Clob clob = mock(Clob.class);
        when(clob.length()).thenReturn(4L);
        when(clob.getSubString(1, 4)).thenReturn("long");
        List<Map<String, Object>> rows = PortRows.listOf(List.of(Map.<String, Object>of("MY_TEXT", clob)), Map.class);
        assertThat(rows).containsExactly(Map.of("myText", "long"));
    }
}
