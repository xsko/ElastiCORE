package io.elasticore.base.model.pub.rules.schema.erd;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the tables of a diagram are.
 *
 * The schema says nothing of a picture but which domain made a table, so
 * each domain is an area with its tables in columns inside, shortest column
 * first.
 *
 * The colours are data: the values a ChartDB diagram file holds for a table
 * and for areas, as the first ChartDB converter of this project listed them
 * (issue #357). No code of ChartDB's (AGPL-3.0) is used.
 */
final class ChartDbLayout {

    static final String TABLE_COLOR = "#8eb7ff";
    private static final String[] AREA_COLORS = {
        "#b067e9", "#8eb7ff", "#4dee8a", "#ffe374", "#ff9f74", "#42e0c0", "#ff6b8a", "#7175fa"
    };
    private static final int TABLE_WIDTH = 337;
    private static final int COLUMN_GAP = 60;
    private static final int ROW_GAP = 60;
    private static final int PAD = 40;
    private static final int HEADER = 70;
    private static final int AREA_GAP = 120;
    /** ChartDB shows this many fields of a table, and a line for the rest. */
    private static final int SHOWN_FIELDS = 10;

    private ChartDbLayout() {}

    static int height(Map<String, Object> table) {
        int fields = ((List<?>) table.get("fields")).size();
        return 44 + 32 * Math.min(fields, SHOWN_FIELDS + 1);
    }

    /**
     * Places every table, each domain's in an area of its own, and returns the areas. A table of no
     * domain - Envers' revision table, an entity written by hand - is set out under them, in none.
     *
     * @param domains each table's domain, in the tables' order; null for none
     */
    static List<Map<String, Object>> arrange(List<Map<String, Object>> tables, List<String> domains) {
        Map<String, List<Map<String, Object>>> groups = new LinkedHashMap<String, List<Map<String, Object>>>();
        List<Map<String, Object>> loose = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < tables.size(); i++) {
            String domain = domains.get(i);
            if (domain == null) {
                loose.add(tables.get(i));
                continue;
            }
            if (!groups.containsKey(domain)) groups.put(domain, new ArrayList<Map<String, Object>>());
            groups.get(domain).add(tables.get(i));
        }
        List<Map<String, Object>> areas = new ArrayList<Map<String, Object>>();
        int x = 0;
        int y = 0;
        int rowBottom = 0;
        int perRow = groups.size() <= 4 ? 2 : 3;
        for (Map.Entry<String, List<Map<String, Object>>> g : groups.entrySet()) {
            if (!areas.isEmpty() && areas.size() % perRow == 0) {
                x = 0;
                y = rowBottom + AREA_GAP;
            }
            int size = g.getValue().size();
            int[] taken = columns(g.getValue(), x, y, size > 6 ? 3 : size > 1 ? 2 : 1, areas.size());
            Map<String, Object> area = new LinkedHashMap<String, Object>();
            area.put("name", g.getKey());
            area.put("x", x);
            area.put("y", y);
            area.put("width", taken[0]);
            area.put("height", taken[1]);
            area.put("color", AREA_COLORS[areas.size() % AREA_COLORS.length]);
            areas.add(area);
            x += taken[0] + AREA_GAP;
            rowBottom = Math.max(rowBottom, y + taken[1]);
        }
        if (!loose.isEmpty())
            columns(loose, 0, areas.isEmpty() ? 0 : rowBottom + AREA_GAP, Math.min(5, loose.size()), -1);
        return areas;
    }

    /** Sets the tables out in columns from (x, y); returns the width and height they take, padding included. */
    private static int[] columns(List<Map<String, Object>> tables, int x, int y, int columns, int area) {
        int[] columnY = new int[columns];
        for (int c = 0; c < columns; c++) columnY[c] = y + HEADER;
        for (Map<String, Object> t : tables) {
            int c = 0;
            for (int i = 1; i < columns; i++) if (columnY[i] < columnY[c]) c = i;
            t.put("x", x + PAD + c * (TABLE_WIDTH + COLUMN_GAP));
            t.put("y", columnY[c]);
            if (area >= 0) t.put("parentArea", area);
            columnY[c] += height(t) + ROW_GAP;
        }
        int bottom = 0;
        for (int c = 0; c < columns; c++) bottom = Math.max(bottom, columnY[c]);
        return new int[] {PAD * 2 + columns * TABLE_WIDTH + (columns - 1) * COLUMN_GAP, bottom - y - ROW_GAP + PAD};
    }
}
