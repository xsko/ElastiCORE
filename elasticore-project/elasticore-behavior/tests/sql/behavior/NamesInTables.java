package behavior;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a naming dictionary calls the tables and columns (words.yml), read off the schema.yml the generator writes: the
 * tests go on saying {@code order_line} and {@code orderOrderId}. Without a dictionary the names are as they are said.
 */
class NamesInTables {

    private static final Pattern ENTITY = Pattern.compile(" {2}(\\w+):");
    private static final Pattern TABLE = Pattern.compile(" {4}table: (\\w+)");
    private static final Pattern FIELD =
            Pattern.compile(" {6}(\\w+): (\\w+)\\S* @(?:Column\\(name = \"(\\w+)\"|foreignKey\\((\\w+)\\)).*");

    /** order_line -> SH_ORD_LN, and by that name in lower case lineId -> ln_id. */
    private final Map<String, String> tables = new HashMap<>();

    private final Map<String, Map<String, String>> columns = new HashMap<>();

    static NamesInTables ofTheCombination() {
        NamesInTables names = new NamesInTables();
        if (Boolean.getBoolean("behavior.naming")) names.read("/blueprint/schema.yml");
        return names;
    }

    String table(String said) {
        return tables.getOrDefault(said, said);
    }

    String column(String table, String field) {
        String named = columnsOf(table).get(field);
        return named != null ? named : field.replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT);
    }

    /** The field a column of the table holds: the inverse of {@link #column}. */
    String field(String table, String column) {
        String said = column.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> e : columnsOf(table).entrySet()) {
            if (e.getValue().equals(said)) return e.getKey();
        }
        StringBuilder name = new StringBuilder();
        for (String part : said.split("_")) {
            name.append(name.length() == 0 ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
        }
        return name.toString();
    }

    private Map<String, String> columnsOf(String table) {
        return columns.getOrDefault(table(table).toLowerCase(Locale.ROOT), Map.of());
    }

    private void read(String resource) {
        Map<String, String> keys = new HashMap<>();
        // The entities keyed by a relation, and what it points at.
        Map<String, String> keyed = new HashMap<>();
        // The relations once every key is known.
        List<Runnable> relations = new ArrayList<>();
        try (InputStream in = NamesInTables.class.getResourceAsStream(resource);
                BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String entity = null;
            Map<String, String> held = null;
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                Matcher m = ENTITY.matcher(line);
                if (m.matches()) entity = m.group(1);
                m = TABLE.matcher(line);
                if (m.matches()) {
                    tables.put(entity.replaceAll("(?<=.)([A-Z])", "_$1").toLowerCase(Locale.ROOT), m.group(1));
                    held = columns.computeIfAbsent(m.group(1).toLowerCase(Locale.ROOT), t -> new LinkedHashMap<>());
                }
                m = FIELD.matcher(line);
                if (!m.matches()) continue;
                if (line.contains("@Id")) {
                    keys.put(entity, m.group(1));
                    if (m.group(4) != null) keyed.put(entity, m.group(2));
                }
                if (m.group(3) != null) held.put(m.group(1), m.group(3).toLowerCase(Locale.ROOT));
                else relations.add(relation(
                            held,
                            m.group(1),
                            keys,
                            keyed,
                            m.group(2),
                            m.group(4).toLowerCase(Locale.ROOT)));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        relations.forEach(Runnable::run);
    }

    /** A relation's column is said as it is without a dictionary, unless a field of the row's own holds it. */
    private static Runnable relation(
            Map<String, String> held,
            String field,
            Map<String, String> keys,
            Map<String, String> keyed,
            String target,
            String column) {
        return () -> {
            StringBuilder name = new StringBuilder(field);
            for (String at = target; at != null; at = keyed.get(at)) {
                String key = keys.get(at);
                name.append(Character.toUpperCase(key.charAt(0))).append(key.substring(1));
            }
            if (!held.containsValue(column)) held.put(name.toString(), column);
        };
    }
}
