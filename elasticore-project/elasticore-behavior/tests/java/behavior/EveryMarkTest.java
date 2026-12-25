package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every mark that hides a field, masks it or keeps a request out, alone and with each other, on the row's own field and on
 * a part of a value object in each place one can stand. What is expected of a pair is what the two say together: a request
 * sets what no mark forbids, and an answer shows what no mark hides.
 */
class EveryMarkTest extends Behavior {

    private enum Shown {
        AS_IT_IS,
        MASKED,
        MASKED_IN_A_LIST,
        NEVER
    }

    /** What one mark says: whether a create and an update may set the field, and how an answer shows it. */
    private record Says(boolean created, boolean updated, Shown shown) {}

    /** The names of the fields in veil.yml are these, a pair is the two behind each other: woro is @writeonly @readonly. */
    private static final Map<String, Says> MARKS = new LinkedHashMap<>();

    static {
        MARKS.put("pl", new Says(true, true, Shown.AS_IT_IS));
        MARKS.put("ro", new Says(false, false, Shown.AS_IT_IS));
        MARKS.put("ni", new Says(false, false, Shown.AS_IT_IS));
        MARKS.put("wo", new Says(true, true, Shown.NEVER));
        MARKS.put("nt", new Says(true, true, Shown.NEVER));
        MARKS.put("ji", new Says(false, false, Shown.NEVER));
        MARKS.put("vr", new Says(false, false, Shown.AS_IT_IS));
        MARKS.put("vw", new Says(true, true, Shown.NEVER));
        MARKS.put("vc", new Says(true, false, Shown.AS_IT_IS));
        MARKS.put("vu", new Says(false, true, Shown.AS_IT_IS));
        MARKS.put("fx", new Says(true, false, Shown.AS_IT_IS));
        MARKS.put("mk", new Says(true, true, Shown.MASKED));
        MARKS.put("ml", new Says(true, true, Shown.MASKED_IN_A_LIST));
        MARKS.put("js", new Says(true, true, Shown.AS_IT_IS));
        // Jackson's own annotations, @dto:...JsonIgnore and JsonProperty(access, name), as they are or named in
        // env.yml.
        MARKS.put("ig", new Says(false, false, Shown.NEVER));
        MARKS.put("rx", new Says(false, false, Shown.AS_IT_IS));
        MARKS.put("wx", new Says(true, true, Shown.NEVER));
        MARKS.put("jn", new Says(true, true, Shown.AS_IT_IS));
    }

    static final String[] FIELDS = ("pl ro ni wo nt ji vr vw vc vu fx mk ml js woro woni ntro ntni wofx ntfx vwro vwni"
                    + " vwfx jiro jifx mkro mkni mkwo mknt mkji mkvr mkvw mkvc mkvu mkfx mlro mlni mlvr mlvw mlfx jsro jswo jsvw"
                    + " jsmk woromk vwromk jsromk")
            .split(" ");

    /** The fields of hood.yml: an annotation of Jackson's, alone and with a mark. */
    private static final String[] TOLD =
            ("pl ig rx wx jn igro igwo igji igvr igfx igmk rxro rxni rxwo rxnt rxji rxvw rxvc rxfx rxmk wxro wxwo"
                            + " wxnt wxji wxvr wxfx wxmk jnro jnwo jnji jnvw jnmk jnrx jsig jsrx jswx")
                    .split(" ");

    /**
     * Where the fields stand: the path in the JSON, and whether the DTO holds the value there itself - it is sent whole, so
     * of its views only read counts (annotation guide, {@code @view}).
     */
    private record Place(boolean whole, Object... path) {

        boolean inAList() {
            return path.length > 1 && path[1] instanceof Integer;
        }

        /** Not of members, each of which has a key. */
        boolean inAListOfValues() {
            return inAList() && !path[0].equals("lines");
        }

        @Override
        public String toString() {
            StringBuilder out = new StringBuilder();
            for (Object p : path) out.append(p instanceof Integer ? "[" + p + "]" : (out.length() == 0 ? "" : ".") + p);
            return out.length() == 0 ? "the row" : out.toString();
        }
    }

    /** The marks of a field, those of its views left out where they do not count. */
    private static Says says(String field, boolean whole) {
        boolean created = true;
        boolean updated = true;
        Shown shown = Shown.AS_IT_IS;
        for (int i = 0; i < field.length(); i += 2) {
            String mark = field.substring(i, i + 2);
            Says one = MARKS.get(mark);
            if (!whole || !List.of("vr", "vc", "vu").contains(mark)) {
                created &= one.created();
                updated &= one.updated();
            }
            if (one.shown().compareTo(shown) > 0) shown = one.shown();
        }
        return new Says(created, updated, shown);
    }

    /**
     * Whether an update writes what is sent. {@code @updatable(false)} is the column's: an entry of a list of values, which
     * has no key, is another entry where it says another value, and MongoDB has no such column.
     */
    private static boolean updates(String field, Place place) {
        // A field of the row itself: @updatable(false) keeps the stored value in every store (the mapper keeps it in
        // MongoDB, where no column says so).
        boolean columns = (membersAreRows() || place.path().length == 0) && !place.inAListOfValues();
        return says(
                        columns ? field : field.length() > 2 ? field.replace("fx", "") : field.replace("fx", "pl"),
                        place.whole())
                .updated();
    }

    /** What the marks of a relation let a create and an update set, for RelationWordsTest: the same as of a field. */
    static boolean created(String field) {
        return says(field, false).created();
    }

    static boolean updated(String field) {
        return says(field, false).updated();
    }

    /** Whether an answer shows the field, and everywhere as it is. */
    static boolean asItIs(String field) {
        return says(field, true).shown() == Shown.AS_IT_IS;
    }

    /** @json(xjs), JsonProperty("xjn"): the name in the JSON. */
    static String inJson(String field) {
        return field.startsWith("js") || field.startsWith("jn") ? "x" + field : field;
    }

    /** One sequence for all tests: an export has the rows of the others too. */
    private static int number = 1000;

    /** Another value for each field of each place, the places' own by place + field. */
    private Map<String, String> fill(Map<String, Object> body, Rows rows) {
        Map<String, String> sent = new LinkedHashMap<>();
        for (Place place : rows.places) {
            Map<String, Object> holder = holder(body, place.path());
            for (String field : rows.fields) {
                String value = "010-" + (++number) + "-" + (7000 + number % 1000);
                holder.put(inJson(field), value);
                sent.put(place + " " + field, value);
            }
        }
        return sent;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> holder(Map<String, Object> body, Object... path) {
        Object at = body;
        for (int i = 0; i < path.length; i++) {
            if (path[i] instanceof Integer index) {
                at = ((List<Object>) at).get(index);
                continue;
            }
            boolean list = i + 1 < path.length && path[i + 1] instanceof Integer;
            at = ((Map<String, Object>) at)
                    .computeIfAbsent((String) path[i], k -> list ? new ArrayList<>(List.of(of())) : of());
        }
        return (Map<String, Object>) at;
    }

    /** What is stored in a place: of the row or a member of it, or of the entry of a list of values. */
    private static Object part(Map<String, Object> row, List<String> inside, String field) {
        Map<String, Object> at = row;
        StringBuilder column = new StringBuilder();
        for (String name : inside) {
            if (at.get(name) instanceof Map<?, ?> value) at = cast(value);
            else column.append(name).append('_');
        }
        // A column of a table: pane_ro, or what the row's own reading makes of it, paneRo.
        String flat = column + field;
        for (String name : List.of(flat, camel(flat))) if (at.containsKey(name)) return at.get(name);
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> value) {
        return (Map<String, Object>) value;
    }

    private static String camel(String column) {
        StringBuilder out = new StringBuilder();
        for (String p : column.split("_"))
            out.append(out.length() == 0 ? p : Character.toUpperCase(p.charAt(0)) + p.substring(1));
        return out.toString();
    }

    /** A table or collection of rows with the fields in several places, and how what is stored in each is read and written. */
    private abstract class Rows {
        final String table;
        final String key;
        final List<Place> places;
        final String[] fields;
        long id;

        Rows(String table, String key, List<Place> places) {
            this(table, key, places, FIELDS);
        }

        Rows(String table, String key, List<Place> places, String[] fields) {
            this.table = table;
            this.key = key;
            this.places = places;
            this.fields = fields;
        }

        abstract Map<String, Object> rowOf(Place place);

        /** The table the place's columns are in where its rows are ones, and the row's key there. */
        abstract void set(Place place, String part, Object value);

        String path() {
            return "/shop/" + table;
        }

        List<String> inside(Place place) {
            List<String> out = new ArrayList<>();
            for (int i = place.inAList() ? 2 : 0; i < place.path().length; i++) out.add((String) place.path()[i]);
            return out;
        }

        Map<String, Object> stored() {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Place place : places) {
                Map<String, Object> row = rowOf(place);
                for (String field : fields) out.put(place + " " + field, part(row, inside(place), field));
            }
            return out;
        }

        void setTo(Place place, String field, String value) {
            String part = String.join(".", inside(place));
            set(place, part.isEmpty() ? field : part + "." + field, value);
        }

        /** The path of a document's part, lines.0.pane.ro. */
        String inTheDocument(Place place, String part) {
            return place.inAList() ? place.path()[0] + "." + place.path()[1] + "." + part : part;
        }
    }

    private void everyMarkHolds(Rows rows) {
        Map<String, Object> body = of("name", "every mark");
        Map<String, String> sent = fill(body, rows);
        rows.id = post(VISITOR, rows.path(), body).is(200).id(rows.key);
        Map<String, Object> created = rows.stored();
        List<String> wrong = new ArrayList<>();
        Map<String, Object> now = new LinkedHashMap<>(created);
        for (Place place : rows.places) {
            for (String field : rows.fields) {
                String at = place + " " + field;
                boolean set = says(field, place.whole()).created();
                if (set != sent.get(at).equals(created.get(at)))
                    wrong.add("a create " + (set ? "loses " : "stores ") + at + ": " + created.get(at));
                if (set) continue;
                // What the server sets, as code of the application would.
                String value = "010-" + (++number) + "-" + (7000 + number % 1000);
                rows.setTo(place, field, value);
                now.put(at, value);
            }
        }
        assertThat(rows.stored()).isEqualTo(now);

        Answer read = get(VISITOR, rows.path() + "/" + rows.id).is(200);
        shown(rows, read.body(), false, now, wrong, "a read");
        JsonNode found = null;
        for (JsonNode row : post(VISITOR, rows.path() + "/search", of()).is(200).at("content")) {
            if (row.path(rows.key).asLong() == rows.id) found = row;
        }
        assertThat(found).as("the row in its search").isNotNull();
        shown(rows, found, true, now, wrong, "a search");
        String file =
                send(VISITOR, "POST", rows.path() + "/export", of()).is(200).text();
        now.forEach((at, value) -> {
            Shown how = says(at.substring(at.lastIndexOf(' ') + 1), true).shown();
            if (how != Shown.AS_IT_IS && file.contains((String) value))
                wrong.add("the export has " + at + ": " + value);
        });
        assertThat(wrong).isEmpty();

        // Sent back as it was read, nothing changes.
        put(VISITOR, rows.path(), sentBack(read, "name", "every mark")).is(200);
        assertThat(rows.stored()).isEqualTo(now);
        put(VISITOR, rows.path() + "/batch", list(sentBack(read, "name", "every mark")))
                .is(200);
        assertThat(rows.stored()).isEqualTo(now);

        // With other values in every field, what the marks let through does, and no more.
        Map<String, Object> other = sentBack(read, "name", "every mark");
        Map<String, String> forged = fill(other, rows);
        put(VISITOR, rows.path(), other).is(200);
        Map<String, Object> after = rows.stored();
        for (Place place : rows.places) {
            for (String field : rows.fields) {
                String at = place + " " + field;
                boolean set = updates(field, place);
                Object expected = set ? forged.get(at) : now.get(at);
                if (!expected.equals(after.get(at))) {
                    wrong.add("an update " + (set ? "loses " : "writes ") + at + ": " + now.get(at) + " -> "
                            + after.get(at));
                }
            }
        }
        assertThat(wrong).isEmpty();
    }

    private void shown(
            Rows rows, JsonNode answer, boolean inAList, Map<String, Object> stored, List<String> wrong, String by) {
        for (Place place : rows.places) {
            JsonNode at = answer;
            for (Object p : place.path()) at = p instanceof Integer index ? at.path(index) : at.path((String) p);
            for (String field : rows.fields) {
                String name = place + " " + field;
                String value = (String) stored.get(name);
                Shown how = says(field, place.whole()).shown();
                if (how == Shown.MASKED_IN_A_LIST) how = inAList || place.inAList() ? Shown.MASKED : Shown.AS_IT_IS;
                String expected = how == Shown.NEVER
                        ? null
                        : how == Shown.MASKED ? value.replaceFirst("-\\d+-", "-****-") : value;
                String got = at.path(inJson(field)).isTextual()
                        ? at.path(inJson(field)).asText()
                        : null;
                if (expected == null ? got != null : !expected.equals(got))
                    wrong.add(by + " shows " + name + " as " + got + " for " + expected);
            }
        }
    }

    @Test
    @DisplayName(
            "GET /schema/info and the OpenAPI document say of each field, in each place, what the application does with it")
    void theDocuments() {
        List<String> wrong = new ArrayList<>();
        JsonNode info = get(VISITOR, "/shop/veil/schema/info").is(200).at("fields");
        for (String field : FIELDS) said(wrong, "/schema/info", new Place(false), field, info.path(field));
        JsonNode schemas = documented();
        List<Place> places = List.of(
                new Place(false),
                new Place(WHOLE, "pane"),
                new Place(WHOLE, "shade"),
                new Place(false, "lines", 0),
                new Place(WHOLE, "lines", 0, "pane"));
        for (Place place : places) {
            JsonNode schema = schemas.path("VeilDTO");
            for (Object p : place.path())
                if (p instanceof String name)
                    schema = heldIn(schemas, schema.path("properties").path(name));
            assertThat(schema.path("properties").isEmpty())
                    .as(place + " in " + schemas)
                    .isFalse();
            for (String field : FIELDS)
                said(
                        wrong,
                        "the OpenAPI document",
                        place,
                        field,
                        schema.path("properties").path(inJson(field)));
        }
        assertThat(wrong).isEmpty();
    }

    /** The schema a property refers to: as it is, in a list, or beside a null. */
    private static JsonNode heldIn(JsonNode schemas, JsonNode property) {
        for (JsonNode ref : property.findValues("$ref")) {
            return schemas.path(ref.asText().substring(ref.asText().lastIndexOf('/') + 1));
        }
        return property;
    }

    /** What a request may set, in a create or an update, and no answer shows is write-only; the other way round, read-only. */
    private static void said(List<String> wrong, String by, Place place, String field, JsonNode property) {
        Says says = says(field, place.whole());
        boolean set = says.created() || says.updated();
        boolean shown = says.shown() != Shown.NEVER;
        String expected = set ? shown ? "a field" : "writeOnly" : shown ? "readOnly" : "nothing";
        String got = property.isMissingNode()
                ? "nothing"
                : property.path("readOnly").asBoolean()
                        ? "readOnly"
                        : property.path("writeOnly").asBoolean() ? "writeOnly" : "a field";
        if (!expected.equals(got)) wrong.add(by + " says of " + place + " " + field + ": " + got + ", not " + expected);
    }

    /** Whether the DTO of the combination holds a value object as itself: everywhere but in layered JPA. */
    static final boolean WHOLE = !(LAYERED && "jpa".equals(STORE));

    @Test
    @DisplayName("a field of the row, and a part of a value it declares or takes over from a class above")
    void onARow() {
        everyMarkHolds(
                new Rows(
                        "veil",
                        "veilId",
                        List.of(new Place(false), new Place(WHOLE, "pane"), new Place(WHOLE, "shade"))) {
                    @Override
                    Map<String, Object> rowOf(Place place) {
                        return stored.row(table, key, id);
                    }

                    @Override
                    void set(Place place, String part, Object value) {
                        stored.set(table, key, id, part, value);
                    }
                });
    }

    @Test
    @DisplayName(
            "the same with an annotation of Jackson's, alone and beside a mark: the class has one, for what both say")
    void toldToJacksonToo() {
        everyMarkHolds(
                new Rows(
                        "hood",
                        "hoodId",
                        List.of(new Place(false), new Place(WHOLE, "rim"), new Place(WHOLE, "brim")),
                        TOLD) {
                    @Override
                    String path() {
                        return "/account/hood";
                    }

                    @Override
                    Map<String, Object> rowOf(Place place) {
                        return stored.row(table, key, id);
                    }

                    @Override
                    void set(Place place, String part, Object value) {
                        stored.set(table, key, id, part, value);
                    }
                });
    }

    @Test
    @DisplayName("the same of a member, and of a value a member holds")
    void onAMember() {
        membersAreWritten();
        everyMarkHolds(
                new Rows(
                        "veil", "veilId", List.of(new Place(false, "lines", 0), new Place(WHOLE, "lines", 0, "pane"))) {

                    private long line() {
                        return get(VISITOR, path() + "/" + id)
                                .is(200)
                                .at("lines")
                                .get(0)
                                .path("lineId")
                                .asLong();
                    }

                    @Override
                    Map<String, Object> rowOf(Place place) {
                        return stored.memberOf(table, id, "lines", "veil_line", "lineId", line());
                    }

                    @Override
                    void set(Place place, String part, Object value) {
                        if (membersAreRows()) stored.set("veil_line", "lineId", line(), part, value);
                        else stored.set(table, key, id, inTheDocument(place, part), value);
                    }
                });
    }

    @Test
    @DisplayName("the same one step further in, in the entries of a list of values, and in a value of such an entry")
    void furtherIn() {
        valuesHoldValues();
        // The entries are held as DTOs in every combination; what they hold is a value again.
        everyMarkHolds(
                new Rows(
                        "screen",
                        "screenId",
                        List.of(
                                new Place(WHOLE, "box", "pane"),
                                new Place(false, "slats", 0),
                                new Place(WHOLE, "racks", 0, "bar"))) {
                    @Override
                    Map<String, Object> rowOf(Place place) {
                        return place.inAList()
                                ? stored.valuesOf(table, key, id, (String) place.path()[0])
                                        .get(0)
                                : stored.row(table, key, id);
                    }

                    @Override
                    void set(Place place, String part, Object value) {
                        if (place.inAList() && membersAreRows())
                            stored.set("screen_" + place.path()[0], "screenScreenId", id, part, value);
                        else stored.set(table, key, id, inTheDocument(place, part), value);
                    }
                });
    }
}
