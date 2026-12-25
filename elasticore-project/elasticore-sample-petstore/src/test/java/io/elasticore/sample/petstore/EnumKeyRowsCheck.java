package io.elasticore.sample.petstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.ColumnType;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.EnumKeyCodes;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.SchemaWriter;
import io.elasticore.base.model.pub.rules.schema.Table;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The statements for rows whose key, an enumeration, was kept by the constant's number before 3.1, on whichever database
 * the test runs: tables as Hibernate made them, with a number column and names of its own, and as the project's script did.
 */
class EnumKeyRowsCheck {

    private static final String[] TABLES = {"ek_remark", "ek_topic_aud", "ek_topic"};

    @Autowired JdbcTemplate jdbc;

    /** A key, a reference to it with an index, and the key in one of two fields, as an audit table has it. */
    private static Schema schema() {
        EnumKeyCodes.Key key = new EnumKeyCodes.Key("Topic", "kind", List.of("WOD", "IRN"));
        Column kind = Column.of("kind", ColumnType.TEXT).length(3).nullable(false).enumKey(key);
        Schema s = new Schema();
        s.table(new Table("ek_topic", "Topic").column(kind).primaryKey("kind"));
        s.table(new Table("ek_topic_aud", "Topic (audit)")
                .column(kind)
                .column(Column.of("rev", ColumnType.INTEGER).nullable(false))
                .primaryKey("kind", "rev"));
        s.table(new Table("ek_remark", "Remark")
                .column(Column.of("remark_id", ColumnType.BIGINT).nullable(false))
                .column(kind.named("topic_kind").nullable(true))
                .primaryKey("remark_id")
                .index(new Table.Index("idx_ek_remark", List.of("topic_kind", "remark_id"), false))
                .foreignKey(new Table.ForeignKey(
                        "fk_ek_remark_topic", List.of("topic_kind"), "ek_topic", List.of("kind"))));
        return s;
    }

    private Database database() {
        String name = jdbc.execute((ConnectionCallback<String>) c -> c.getMetaData().getDatabaseProductName());
        return name.contains("Oracle")
                ? Database.ORACLE
                : name.contains("Microsoft")
                        ? Database.SQLSERVER
                        : name.contains("PostgreSQL") ? Database.POSTGRESQL : Database.H2;
    }

    /** Hibernate's: a number, a check of its own on it, and a foreign key called by a hash. */
    private void byHibernate(Database db) {
        String number = db.type(Column.of("kind", ColumnType.TINYINT));
        jdbc.execute("CREATE TABLE ek_topic (kind " + number + " NOT NULL CHECK (kind BETWEEN 0 AND 1), PRIMARY KEY (kind))");
        jdbc.execute("CREATE TABLE ek_topic_aud (kind " + number + " NOT NULL, rev INTEGER NOT NULL, PRIMARY KEY (rev, kind))");
        jdbc.execute("CREATE TABLE ek_remark (remark_id " + db.type(Column.of("remark_id", ColumnType.BIGINT))
                + " NOT NULL, topic_kind " + number + " CHECK (topic_kind BETWEEN 0 AND 1), PRIMARY KEY (remark_id))");
        jdbc.execute("ALTER TABLE ek_remark ADD CONSTRAINT FKq3kx8 FOREIGN KEY (topic_kind) REFERENCES ek_topic (kind)");
        jdbc.execute("CREATE INDEX idx_ek_remark ON ek_remark (topic_kind, remark_id)");
        rows("0", "1");
    }

    private void byScript(Database db) {
        for (String statement : SchemaWriter.body(schema(), db).split(";"))
            if (!statement.isBlank()) jdbc.execute(statement.trim());
        rows("'0'", "'1'");
    }

    private void rows(String first, String second) {
        for (String kind : new String[] {first, second}) {
            jdbc.update("INSERT INTO ek_topic (kind) VALUES (" + kind + ")");
            jdbc.update("INSERT INTO ek_topic_aud (kind, rev) VALUES (" + kind + ", 1)");
        }
        jdbc.update("INSERT INTO ek_remark (remark_id, topic_kind) VALUES (1, " + second + ")");
        jdbc.update("INSERT INTO ek_remark (remark_id, topic_kind) VALUES (2, NULL)");
    }

    void takeTheirCodes() {
        Database db = database();
        EnumKeyCodes keys = EnumKeyCodes.in(schema(), (t, c) -> true);
        // The form for Hibernate's tables takes the script's as well.
        for (String made : new String[] {"Hibernate", "script", "script in place"}) {
            try {
                if (made.equals("Hibernate")) byHibernate(db);
                else byScript(db);
                List<String> statements = made.equals("script in place") ? keys.numbersInPlace(db) : keys.numbersReplaced(db, 0);
                for (int turn = 1; turn <= 2; turn++) {
                    for (String statement : statements) {
                        try {
                            jdbc.execute(statement);
                        } catch (DataAccessException e) {
                            throw new AssertionError(db + ", tables by " + made + ", run " + turn + ": " + statement, e);
                        }
                    }
                    String at = db + ", tables by " + made + ", run " + turn;
                    assertThat(read("SELECT kind FROM ek_topic ORDER BY kind")).as(at).containsExactly("IRN", "WOD");
                    assertThat(read("SELECT kind FROM ek_topic_aud ORDER BY kind")).as(at).containsExactly("IRN", "WOD");
                    assertThat(read("SELECT topic_kind FROM ek_remark ORDER BY remark_id")).as(at).containsExactly("IRN", null);
                }
                // The keys are there again.
                assertThatThrownBy(() -> jdbc.update("INSERT INTO ek_topic (kind) VALUES ('WOD')"))
                        .as(made + ": the key")
                        .isInstanceOf(DataAccessException.class);
                assertThatThrownBy(() -> jdbc.update("INSERT INTO ek_remark (remark_id, topic_kind) VALUES (3, 'XXX')"))
                        .as(made + ": the foreign key")
                        .isInstanceOf(DataAccessException.class);
            } finally {
                for (String table : TABLES) dropped(table);
            }
        }
    }

    /** Codes of the other types, and codes that are the numbers of other constants, of which 1, 2 and 3 are the usual ones. */
    void takeCodesOfEveryType() {
        Database db = database();
        codes(db, Column.of("kind", ColumnType.INTEGER), "1", "2", "3");
        codes(db, Column.of("kind", ColumnType.BIGINT), "3000000000", "0", "1");
        codes(db, Column.of("kind", ColumnType.DECIMAL).decimal(5, 2), "1.5", "2.25", "0");
        codes(db, Column.of("kind", ColumnType.TEXT).length(3), "1", "2", "0");
        codes(db, Column.of("kind", ColumnType.BOOLEAN), "true", "false");
    }

    private void codes(Database db, Column of, String... codes) {
        EnumKeyCodes.Key key = new EnumKeyCodes.Key("Topic", "kind", List.of(codes));
        Schema schema = new Schema();
        schema.table(new Table("ek_code", "Topic")
                .column(of.nullable(false).enumKey(key))
                .column(Column.of("label", ColumnType.INTEGER))
                .primaryKey("kind"));
        EnumKeyCodes keys = EnumKeyCodes.in(schema, (t, c) -> true);
        for (String made : new String[] {"Hibernate", "script", "script in place"}) {
            String at = db + ", " + of.type + ", table by " + made;
            boolean number = made.equals("Hibernate");
            try {
                if (number)
                    jdbc.execute("CREATE TABLE ek_code (kind " + db.type(Column.of("kind", ColumnType.TINYINT))
                            + " NOT NULL CHECK (kind BETWEEN 0 AND 2), label INTEGER, PRIMARY KEY (kind))");
                else jdbc.execute(SchemaWriter.body(schema, db).split(";")[0].trim());
                for (int i = 0; i < codes.length; i++) {
                    boolean yes = of.type == ColumnType.BOOLEAN && !number;
                    String had = number ? "" + i : literal(db, of, yes ? String.valueOf(i == 1) : String.valueOf(i));
                    jdbc.update("INSERT INTO ek_code (kind, label) VALUES (" + had + ", " + i + ")");
                }
                for (String statement :
                        made.equals("script in place") ? keys.numbersInPlace(db) : keys.numbersReplaced(db, 0)) {
                    try {
                        jdbc.execute(statement);
                    } catch (DataAccessException e) {
                        throw new AssertionError(at + ": " + statement, e);
                    }
                }
                for (int i = 0; i < codes.length; i++)
                    assertThat(read("SELECT label FROM ek_code WHERE kind = " + literal(db, of, codes[i])))
                            .as(at + ": " + codes[i])
                            .containsExactly("" + i);
                assertThatThrownBy(() ->
                                jdbc.update("INSERT INTO ek_code (kind) VALUES (" + literal(db, of, codes[0]) + ")"))
                        .as(at + ": the key")
                        .isInstanceOf(DataAccessException.class);
            } finally {
                dropped("ek_code");
            }
        }
    }

    private static String literal(Database db, Column of, String value) {
        if (of.type == ColumnType.TEXT) return "'" + value + "'";
        boolean bit = db == Database.ORACLE || db == Database.SQLSERVER;
        return of.type == ColumnType.BOOLEAN && bit ? (value.equals("true") ? "1" : "0") : value;
    }

    private List<String> read(String sql) {
        return jdbc.queryForList(sql, String.class);
    }

    private void dropped(String table) {
        try {
            jdbc.execute("DROP TABLE " + table);
        } catch (DataAccessException notThere) {
            // The making of it failed, and that is what the test says.
        }
    }
}
