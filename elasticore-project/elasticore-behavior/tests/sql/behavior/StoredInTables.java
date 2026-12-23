package behavior;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** The tables of JPA and MyBatis: {@code goodsId} is the column {@code goods_id}. */
@Component
class StoredInTables implements Stored {

    private final JdbcTemplate jdbc;

    StoredInTables(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, Object> row(String table, String keyField, Object key) {
        List<Map<String, Object>> rows =
                jdbc.queryForList("SELECT * FROM " + table + " WHERE " + column(keyField) + " = ?", key);
        return rows.isEmpty() ? null : byField(rows.get(0));
    }

    @Override
    public List<Map<String, Object>> linesOf(Object orderId) {
        return list("SELECT * FROM order_line WHERE order_order_id = ? ORDER BY line_id", orderId);
    }

    @Override
    public List<Map<String, Object>> stepsOf(Object planNo) {
        return list("SELECT * FROM plan_step WHERE plan_plan_no = ? ORDER BY step_no", planNo);
    }

    @Override
    public Map<String, Object> memberOf(String rootTable, Object rootKey, String list, String table, String keyField, Object key) {
        return row(table, keyField, key);
    }

    private List<Map<String, Object>> list(String sql, Object key) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : jdbc.queryForList(sql, key)) out.add(byField(row));
        return out;
    }

    private static String column(String field) {
        return field.replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT);
    }

    private static Map<String, Object> byField(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : row.entrySet()) {
            StringBuilder name = new StringBuilder();
            for (String part : e.getKey().toLowerCase(Locale.ROOT).split("_")) {
                name.append(name.length() == 0 ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
            }
            out.put(name.toString(), e.getValue());
        }
        return out;
    }
}
