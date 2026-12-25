package behavior;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The tables of JPA and MyBatis: {@code goodsId} is the column {@code goods_id}, or what the naming dictionary says. */
@Component
class StoredInTables implements Stored {

    private final JdbcTemplate jdbc;
    private final NamesInTables names = NamesInTables.ofTheCombination();

    StoredInTables(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, Object> row(String table, String keyField, Object key) {
        List<Map<String, Object>> rows =
                jdbc.queryForList("SELECT * FROM " + names.table(table) + " WHERE " + names.column(table, keyField) + " = ?", key);
        return rows.isEmpty() ? null : byField(table, rows.get(0));
    }

    @Override
    public Object named(String table, String keyField, Object key, String name) {
        String sql = "SELECT " + name + " FROM " + names.table(table) + " WHERE " + names.column(table, keyField) + " = ?";
        return jdbc.queryForObject(sql, Object.class, key);
    }

    @Override
    public void set(String table, String keyField, Object key, String part, Object value) {
        String column = part.indexOf('.') < 0 ? names.column(table, part) : part.replace('.', '_');
        int rows = jdbc.update(
                "UPDATE " + names.table(table) + " SET " + column + " = ? WHERE " + names.column(table, keyField)
                        + " = ?",
                value,
                key);
        if (rows != 1) throw new AssertionError(rows + " rows of " + table + " for " + key);
    }

    @Override
    public List<Map<String, Object>> valuesOf(String table, String keyField, Object key, String list) {
        String owner = keyField.replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> each : jdbc.queryForList("SELECT * FROM " + names.table(table) + "_" + list)) {
            Map<String, Object> entry = new LinkedHashMap<>();
            each.forEach((column, value) -> entry.put(column.toLowerCase(Locale.ROOT), value));
            boolean mine = entry.keySet().stream().anyMatch(c -> c.endsWith(owner) && key.equals(entry.get(c)));
            if (mine) out.add(entry);
        }
        return out;
    }

    @Override
    public List<Map<String, Object>> linesOf(Object orderId) {
        return list("order_line", "orderOrderId", orderId, "lineId");
    }

    @Override
    public List<Map<String, Object>> stepsOf(Object planNo) {
        return list("plan_step", "planPlanNo", planNo, "stepNo");
    }

    @Override
    public Map<String, Object> memberOf(String rootTable, Object rootKey, String list, String table, String keyField, Object key) {
        return row(table, keyField, key);
    }

    private List<Map<String, Object>> list(String table, String rootField, Object root, String keyField) {
        String sql = "SELECT * FROM " + names.table(table) + " WHERE " + names.column(table, rootField)
                + " = ? ORDER BY " + names.column(table, keyField);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList(sql, root)) out.add(byField(table, row));
        return out;
    }

    private Map<String, Object> byField(String table, Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        row.forEach((column, value) -> out.put(names.field(table, column), value));
        return out;
    }
}
