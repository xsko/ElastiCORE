package dddmybatis;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * What the generator writes for SQL Server where the field that holds a relation's key (@joinBy) is longer or shorter than
 * that key. The statements are those of db/schema-sqlserver.sql for such a model; no sample has one.
 */
@Tag("database")
@EnabledIfEnvironmentVariable(named = "ELASTICORE_IT_SQLSERVER_URL", matches = ".+")
class KeyOfAnotherLengthOnSqlServerTest {

    @ParameterizedTest
    @ValueSource(ints = {20, 8})
    @DisplayName("a foreign key goes from a column of another length to the key, NVARCHAR(12)")
    void foreignKey(int length) throws Exception {
        Map<String, String> db = TestDatabase.fresh("sqlserver", "keylength");
        try (Connection c = DriverManager.getConnection(
                        db.get("spring.datasource.url"),
                        db.get("spring.datasource.username"),
                        db.get("spring.datasource.password"));
                Statement s = c.createStatement()) {
            s.execute("CREATE TABLE card (card_no NVARCHAR(12) NOT NULL, PRIMARY KEY (card_no))");
            s.execute("CREATE TABLE loan (loan_id BIGINT NOT NULL, noted NVARCHAR(" + length
                    + "), PRIMARY KEY (loan_id))");
            s.execute("ALTER TABLE loan ADD CONSTRAINT fk_loan_card FOREIGN KEY (noted) REFERENCES card (card_no)");
        }
    }
}
