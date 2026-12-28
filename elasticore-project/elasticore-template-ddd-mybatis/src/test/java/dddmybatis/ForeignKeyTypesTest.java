package dddmybatis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.ColumnType;
import io.elasticore.base.model.pub.rules.schema.Database;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Which foreign keys a database makes where the field that holds a relation's key (@joinBy) is of another type than that
 * key: what the generator takes it to make (Database.takes) is asked of the database itself.
 */
@Tag("database")
class ForeignKeyTypesTest {

    private static Column text(int length) {
        return Column.of("c", ColumnType.TEXT).length(length);
    }

    private static Column of(ColumnType type) {
        return Column.of("c", type);
    }

    private static final Column[][] PAIRS = {
        {text(12), text(12)},
        {text(20), text(12)},
        {text(8), text(12)},
        {text(12).ascii(true), text(12)},
        {of(ColumnType.BIGINT), of(ColumnType.BIGINT)},
        {of(ColumnType.INTEGER), of(ColumnType.BIGINT)},
        {of(ColumnType.BIGINT), of(ColumnType.INTEGER)},
        {of(ColumnType.BIGINT), of(ColumnType.DECIMAL).decimal(19, 0)},
        {text(12), of(ColumnType.BIGINT)},
        {of(ColumnType.BIGINT), text(12)},
        {text(36), of(ColumnType.UUID)},
        {of(ColumnType.UUID), of(ColumnType.UUID)}
    };

    @ParameterizedTest
    @EnumSource(
            value = Database.class,
            names = {"POSTGRESQL", "ORACLE", "SQLSERVER"})
    @DisplayName("a foreign key the DDL has is made, and one it leaves out is refused")
    void whatTheDatabaseTakes(Database db) throws Exception {
        assumeTrue(System.getenv(TestDatabase.urlVariable(db.id)) != null);
        Map<String, String> at = TestDatabase.fresh(db.id, "fktypes");
        Map<String, Boolean> written = new LinkedHashMap<>();
        Map<String, Boolean> made = new LinkedHashMap<>();
        try (Connection c = DriverManager.getConnection(
                        at.get("spring.datasource.url"),
                        at.get("spring.datasource.username"),
                        at.get("spring.datasource.password"));
                Statement s = c.createStatement()) {
            for (int i = 0; i < PAIRS.length; i++) {
                String own = db.type(PAIRS[i][0]);
                String key = db.type(PAIRS[i][1]);
                s.execute("CREATE TABLE card" + i + " (card_no " + key + " NOT NULL, PRIMARY KEY (card_no))");
                s.execute("CREATE TABLE loan" + i + " (noted " + own + ")");
                String pair = own + " to " + key;
                written.put(pair, db.takes(PAIRS[i][0], PAIRS[i][1], 0));
                try {
                    s.execute("ALTER TABLE loan" + i + " ADD CONSTRAINT fk_loan" + i
                            + " FOREIGN KEY (noted) REFERENCES card" + i + " (card_no)");
                    made.put(pair, true);
                } catch (SQLException refused) {
                    made.put(pair, false);
                }
            }
        }
        assertEquals(written, made);
    }
}
