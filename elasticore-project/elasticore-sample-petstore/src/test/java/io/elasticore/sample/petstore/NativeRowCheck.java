package io.elasticore.sample.petstore;

import static org.assertj.core.api.Assertions.assertThat;

import io.elasticore.springboot3.bean.DbTransactionGateway;
import io.elasticore.springboot3.dbms.meta.SqlQueryInfo;
import jakarta.persistence.EntityManagerFactory;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What a port over JPA answers for a date, a time, a moment and a long value of a table Hibernate does not know, on
 * whichever database the test runs.
 */
class NativeRowCheck {

    /** What the port below answers. */
    public static class Stint {
        LocalDate workDay;
        LocalDateTime startedAt;
        Instant endedAt;
        Instant seenAt;
        String report;
        byte[] photo;
    }

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManagerFactory factory;

    @Autowired
    PlatformTransactionManager transactions;

    public void isReadByAPort() throws Exception {
        String database = jdbc.execute(
                (ConnectionCallback<String>) c -> c.getMetaData().getDatabaseProductName());
        boolean oracle = "Oracle".equals(database);
        boolean sqlServer = database.startsWith("Microsoft");
        boolean postgres = "PostgreSQL".equals(database);
        String moment = sqlServer ? "DATETIMEOFFSET" : "TIMESTAMP WITH TIME ZONE";
        jdbc.execute("CREATE TABLE own_stint (work_day DATE, started_at " + (sqlServer ? "DATETIME2" : "TIMESTAMP")
                + ", ended_at " + moment + ", seen_at " + (oracle ? "TIMESTAMP WITH LOCAL TIME ZONE" : moment)
                + ", report " + (sqlServer ? "NVARCHAR(MAX)" : postgres ? "TEXT" : "CLOB")
                + ", photo " + (sqlServer ? "VARBINARY(MAX)" : postgres ? "BYTEA" : "BLOB") + ")");
        try {
            LocalDate day = LocalDate.of(2026, 10, 3);
            LocalDateTime started = LocalDateTime.of(2026, 10, 3, 14, 5, 6);
            OffsetDateTime ended = OffsetDateTime.parse("2026-10-03T19:20:30-05:00");
            String report = "A long report. ".repeat(3000);
            byte[] photo = report.getBytes(StandardCharsets.US_ASCII);
            jdbc.update(
                    "INSERT INTO own_stint (work_day, started_at, ended_at, seen_at, report, photo) VALUES (?, ?, ?, ?, ?, ?)",
                    Date.valueOf(day),
                    Timestamp.valueOf(started),
                    ended,
                    ended,
                    report,
                    photo);
            String columns = "SELECT work_day, started_at, ended_at, seen_at, report, photo FROM own_stint";

            Stint stint = read(columns, Stint.class);
            assertThat(stint.workDay).isEqualTo(day);
            assertThat(stint.startedAt).isEqualTo(started);
            assertThat(stint.endedAt).isEqualTo(ended.toInstant());
            assertThat(stint.seenAt).isEqualTo(ended.toInstant());
            assertThat(stint.report).isEqualTo(report);
            assertThat(stint.photo).isEqualTo(photo);

            Map<?, ?> row = read(columns, Map.class);
            assertThat(row.get("report")).isEqualTo(report);
            assertThat(row.get("photo")).isEqualTo(photo);
            for (String name : List.of("workDay", "startedAt", "endedAt", "seenAt")) {
                assertThat(row.get(name).getClass().getName()).as(name).startsWith("java.");
            }

            assertThat(read("SELECT MAX(seen_at) FROM own_stint", Instant.class)).isEqualTo(ended.toInstant());
        } finally {
            jdbc.execute("DROP TABLE own_stint");
        }
    }

    /** The one row of the SQL, as the generated adapter of a port over JPA reads it. */
    private <O> O read(String sql, Class<O> type) throws Exception {
        DbTransactionGateway gateway = new DbTransactionGateway(factory);
        SqlQueryInfo entry = new SqlQueryInfo();
        entry.setId("own.stint");
        entry.setSql(sql);
        entry.setNativeQuery("true");
        List<O> rows = new TransactionTemplate(transactions).execute(s -> {
            try {
                return gateway.executeQuery(entry, Collections.emptyMap(), type, null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(rows).hasSize(1);
        return rows.get(0);
    }
}
