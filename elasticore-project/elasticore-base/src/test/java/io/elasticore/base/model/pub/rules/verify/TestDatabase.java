package io.elasticore.base.model.pub.rules.verify;

import java.io.StringReader;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import org.h2.tools.RunScript;

/** An H2 database of a test's own, for the DDL and the migrations a build wrote: names in lower case. */
final class TestDatabase implements AutoCloseable {

    private static final AtomicInteger NUMBER = new AtomicInteger();

    final Connection connection;

    TestDatabase() throws SQLException {
        connection = DriverManager.getConnection("jdbc:h2:mem:checks" + NUMBER.incrementAndGet());
    }

    void run(String script) throws SQLException {
        RunScript.execute(connection, new StringReader(script));
    }

    /** The columns of a table with their types: {role_cd=CHARACTER VARYING(5), total=BIGINT}; none where it is not there. */
    Map<String, String> columns(String table) throws SQLException {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (List<String> row : rows(
                "SELECT COLUMN_NAME, DATA_TYPE, CHARACTER_MAXIMUM_LENGTH FROM INFORMATION_SCHEMA.COLUMNS"
                        + " WHERE LOWER(TABLE_NAME) = ? AND TABLE_SCHEMA = SCHEMA() ORDER BY ORDINAL_POSITION",
                table.toLowerCase(Locale.ROOT))) {
            out.put(
                    row.get(0).toLowerCase(Locale.ROOT),
                    row.get(1) + (row.get(2) == null ? "" : "(" + row.get(2) + ")"));
        }
        return out;
    }

    /** The columns of a table that may not be empty. */
    Set<String> required(String table) throws SQLException {
        Set<String> out = new TreeSet<String>();
        for (List<String> row : rows(
                "SELECT LOWER(COLUMN_NAME) FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = ?"
                        + " AND TABLE_SCHEMA = SCHEMA() AND IS_NULLABLE = 'NO'",
                table.toLowerCase(Locale.ROOT))) out.add(row.get(0));
        return out;
    }

    /** The comments on the columns of a table. */
    Map<String, String> comments(String table) throws SQLException {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (List<String> row : rows(
                "SELECT LOWER(COLUMN_NAME), REMARKS FROM INFORMATION_SCHEMA.COLUMNS WHERE LOWER(TABLE_NAME) = ?"
                        + " AND TABLE_SCHEMA = SCHEMA() AND REMARKS IS NOT NULL",
                table.toLowerCase(Locale.ROOT))) out.put(row.get(0), row.get(1));
        return out;
    }

    /** The columns of each index of a table, the primary key's too. */
    Set<List<String>> indexes(String table) throws SQLException {
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        for (List<String> row : rows(
                "SELECT INDEX_NAME, COLUMN_NAME FROM INFORMATION_SCHEMA.INDEX_COLUMNS WHERE LOWER(TABLE_NAME) = ?"
                        + " AND TABLE_SCHEMA = SCHEMA() ORDER BY INDEX_NAME, ORDINAL_POSITION",
                table.toLowerCase(Locale.ROOT))) {
            out.computeIfAbsent(row.get(0), k -> new ArrayList<String>())
                    .add(row.get(1).toLowerCase(Locale.ROOT));
        }
        return new LinkedHashSet<List<String>>(out.values());
    }

    /**
     * What there is, table by table, a line each: the columns with type, NOT NULL and identity, the indexes, the foreign
     * keys - without the names of the last two.
     */
    Map<String, Set<String>> structure() throws SQLException {
        Map<String, Set<String>> out = new TreeMap<String, Set<String>>();
        for (List<String> c : rows("SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE, CHARACTER_MAXIMUM_LENGTH,"
                + " NUMERIC_PRECISION, NUMERIC_SCALE, IS_NULLABLE, IS_IDENTITY FROM INFORMATION_SCHEMA.COLUMNS"
                + " WHERE TABLE_SCHEMA = SCHEMA()")) {
            boolean decimal = c.get(2).startsWith("NUMERIC") || c.get(2).startsWith("DECIMAL");
            line(
                    out,
                    c.get(0),
                    "column " + c.get(1) + " " + c.get(2) + (c.get(3) == null ? "" : "(" + c.get(3) + ")")
                            + (decimal ? "(" + c.get(4) + "," + c.get(5) + ")" : "")
                            + (c.get(6).equals("NO") ? " NOT NULL" : "")
                            + (c.get(7).equals("YES") ? " IDENTITY" : ""));
        }
        for (List<String> i : rows("SELECT TABLE_NAME, IS_UNIQUE,"
                + " LISTAGG(COLUMN_NAME, ', ') WITHIN GROUP (ORDER BY ORDINAL_POSITION)"
                + " FROM INFORMATION_SCHEMA.INDEX_COLUMNS WHERE TABLE_SCHEMA = SCHEMA()"
                // H2's own, made with a foreign key where the column has no index yet: by the order of the statements.
                + " AND NOT REGEXP_LIKE(INDEX_NAME, '^fk_.*_index_[0-9a-f]+$', 'i')"
                + " GROUP BY TABLE_NAME, INDEX_NAME, IS_UNIQUE")) {
            line(out, i.get(0), (i.get(1).equals("TRUE") ? "unique index (" : "index (") + i.get(2) + ")");
        }
        for (String[] k : foreignKeys()) line(out, k[0], "foreign key " + k[1] + " to " + k[2]);
        return out;
    }

    /** The foreign keys, one line a column: {table, column, table it leads to, column there}. */
    List<String[]> foreignKeys() throws SQLException {
        List<String[]> out = new ArrayList<String[]>();
        for (List<String> table :
                rows("SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = SCHEMA()")) {
            try (ResultSet keys = connection.getMetaData().getImportedKeys(null, "PUBLIC", table.get(0))) {
                while (keys.next()) {
                    out.add(new String[] {
                        table.get(0).toLowerCase(Locale.ROOT),
                        keys.getString("FKCOLUMN_NAME").toLowerCase(Locale.ROOT),
                        keys.getString("PKTABLE_NAME").toLowerCase(Locale.ROOT),
                        keys.getString("PKCOLUMN_NAME").toLowerCase(Locale.ROOT)
                    });
                }
            }
        }
        return out;
    }

    private static void line(Map<String, Set<String>> into, String table, String line) {
        into.computeIfAbsent(table.toLowerCase(Locale.ROOT), k -> new TreeSet<String>())
                .add(line.toLowerCase(Locale.ROOT));
    }

    /** The rows of a query, each value as text. */
    List<List<String>> rows(String sql, Object... args) throws SQLException {
        List<List<String>> out = new ArrayList<List<String>>();
        try (PreparedStatement st = connection.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) st.setObject(i + 1, args[i]);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    List<String> row = new ArrayList<String>();
                    for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) row.add(rs.getString(i));
                    out.add(row);
                }
            }
        }
        return out;
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
