package io.elasticore.springboot3.bean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.hibernate.Session;
import org.hibernate.jdbc.ReturningWork;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A column of a port's row, where the driver answers a class of its own. */
class PortColumnTest {

    @Test
    @DisplayName("Oracle's moments are read as a timestamp, each kind of them")
    void aMomentOfOracles() throws Exception {
        Timestamp at = Timestamp.valueOf("2026-10-03 14:05:06");
        for (Object answered :
                List.of(new oracle.sql.TIMESTAMP(), new oracle.sql.TIMESTAMPTZ(at), new oracle.sql.TIMESTAMPLTZ(at))) {
            ResultSet rs = mock(ResultSet.class);
            when(rs.getObject(2)).thenReturn(answered);
            when(rs.getTimestamp(2)).thenReturn(at);
            assertThat(PortRows.column(rs, 2)).as(answered.getClass().getName()).isEqualTo(at);
        }
    }

    @Test
    @DisplayName("over JPA, Oracle's moments with a zone are read by the driver's own connection, not the pool's")
    void aMomentOfOraclesOverJpa() throws Exception {
        Timestamp at = Timestamp.valueOf("2026-10-03 14:05:06");
        Connection pooled = mock(Connection.class);
        when(pooled.unwrap(oracle.jdbc.OracleConnection.class)).thenReturn(mock(oracle.jdbc.OracleConnection.class));
        Session session = mock(Session.class);
        when(session.doReturningWork(any()))
                .thenAnswer(call -> ((ReturningWork<?>) call.getArgument(0)).execute(pooled));
        EntityManager em = mock(EntityManager.class);
        when(em.unwrap(Session.class)).thenReturn(session);
        assertThat(DbTransactionGateway.moment(new oracle.sql.TIMESTAMPTZ(at), em))
                .isEqualTo(at);
        assertThat(DbTransactionGateway.moment(new oracle.sql.TIMESTAMPLTZ(at), em))
                .isEqualTo(at);
        assertThat(DbTransactionGateway.moment("text", em)).isEqualTo("text");
        assertThat(DbTransactionGateway.moment(null, em)).isNull();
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
    @DisplayName("a map of a row holds a long text and a moment, not the driver's classes")
    void aMapHoldsNoClassOfTheDrivers() throws Exception {
        Clob clob = mock(Clob.class);
        when(clob.length()).thenReturn(4L);
        when(clob.getSubString(1, 4)).thenReturn("long");
        OffsetDateTime at = OffsetDateTime.parse("2026-10-03T19:20:30-05:00");
        Map<String, Object> row = Map.of("MY_TEXT", clob, "MY_TIME", new microsoft.sql.DateTimeOffset(at));
        List<Map<String, Object>> rows = PortRows.listOf(List.of(row), Map.class);
        assertThat(rows).containsExactly(Map.of("myText", "long", "myTime", Timestamp.from(at.toInstant())));
    }
}
