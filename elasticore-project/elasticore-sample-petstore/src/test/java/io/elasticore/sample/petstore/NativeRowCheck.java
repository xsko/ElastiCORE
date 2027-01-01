package io.elasticore.sample.petstore;

import static org.assertj.core.api.Assertions.assertThat;

import io.elasticore.springboot3.bean.PortRows;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What Hibernate answers for a date, a time, a moment and a long value of a table it does not know, on whichever database
 * the test runs, and that a port's DTO takes it.
 */
class NativeRowCheck {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    EntityManager em;

    @Autowired
    PlatformTransactionManager transactions;

    public void isReadAsAPortReadsIt() {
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
            new TransactionTemplate(transactions).executeWithoutResult(s -> {
                Tuple row = (Tuple) em.createNativeQuery(
                                "SELECT work_day, started_at, ended_at, seen_at, report, photo FROM own_stint", Tuple.class)
                        .getSingleResult();
                assertThat(PortRows.value(row.get(0), LocalDate.class)).isEqualTo(day);
                assertThat(PortRows.value(row.get(1), LocalDateTime.class)).isEqualTo(started);
                assertThat(PortRows.value(row.get(2), Instant.class)).isEqualTo(ended.toInstant());
                assertThat(PortRows.value(row.get(3), Instant.class)).isEqualTo(ended.toInstant());
                assertThat(PortRows.value(row.get(4), String.class)).isEqualTo(report);
                assertThat(PortRows.value(row.get(5), byte[].class)).isEqualTo(photo);
            });
        } finally {
            jdbc.execute("DROP TABLE own_stint");
        }
    }
}
