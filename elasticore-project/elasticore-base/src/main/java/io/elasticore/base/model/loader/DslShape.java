package io.elasticore.base.model.loader;

import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.loader.module.EntityModelLoader;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Whether a model file, once YAML has read it, has the shape the loaders take: a section holds its entries by name,
 * an entity its fields by name, a field one line of text. A list where a map belongs, a field without a type or a
 * number for a line ended in a ClassCastException or a NullPointerException of a loader, which named neither the file
 * nor the line.
 *
 * Only what no loader could take is a problem, so a file that loaded still does. What a loader left out without a
 * word is a warning.
 */
public final class DslShape {

    /** One place that is not as the loaders take it: the keys that lead to it, what is there, and what to write. */
    public static final class Finding {
        private final String[] keys;
        private final String text;

        private Finding(List<String> keys, String text) {
            this.keys = keys.toArray(new String[0]);
            this.text = text;
        }

        /** The keys from the top of the file, for its line (DslLocations.place). */
        public String[] keys() {
            return keys.clone();
        }

        public String text() {
            return text;
        }
    }

    private static final String FIELD = "its type and marks on one line, name: string(30)";
    private static final String MODEL = "meta: and fields: under it";

    private final File file;
    private final List<Finding> problems = new ArrayList<Finding>();
    private final List<Finding> warnings = new ArrayList<Finding>();

    private DslShape(File file) {
        this.file = file;
    }

    /**
     * Looks a file's content over. A section with nothing under it is taken out of it: it declares nothing, like a
     * file of comments. A constant of an enumeration written as a number (OPEN: 1) becomes the text of the line.
     */
    public static DslShape of(File file, Map<?, ?> content) {
        DslShape shape = new DslShape(file);
        shape.models(content, ConstantParam.KEYNAME_ENTITY);
        shape.models(content, ConstantParam.KEYNAME_DTO);
        shape.enumerations(content);
        shape.ports(content);
        shape.repositories(content);
        shape.metrics(content);
        return shape;
    }

    /** What the file cannot be loaded with. */
    public List<Finding> problems() {
        return problems;
    }

    /** What is left out of the model. */
    public List<Finding> warnings() {
        return warnings;
    }

    // ---- the sections --------------------------------------------------------------

    private void models(Map<?, ?> content, String section) {
        for (Map.Entry<?, ?> e : entries(content, section, MODEL)) {
            List<String> at = keys(section, e.getKey());
            Map<?, ?> model = entry(at, e.getValue(), MODEL);
            if (model == null) continue;
            text(at, model, ConstantParam.PROPERTY_META, "entity @dto");
            text(at, model, ConstantParam.PROPERTY_DESC, "\"...\"");
            fields(at, model, ConstantParam.PROPERTY_FIELDS);
            queries(at, model);
            if (ConstantParam.KEYNAME_ENTITY.equals(section)) {
                commands(at, model);
                states(at, model);
            }
        }
    }

    private void enumerations(Map<?, ?> content) {
        String expected = "fields: and enum: under it";
        for (Map.Entry<?, ?> e : entries(content, ConstantParam.KEYNAME_ENUMERATION, expected)) {
            List<String> at = keys(ConstantParam.KEYNAME_ENUMERATION, e.getKey());
            if (e.getValue() == null) {
                warnings.add(new Finding(at, name(at) + " has nothing under it - it is left out"));
                continue;
            }
            Map<?, ?> enumeration = entry(at, e.getValue(), expected);
            if (enumeration == null) continue;
            meta(at, enumeration);
            text(at, enumeration, ConstantParam.PROPERTY_DESC, "\"...\"");
            // Its class cannot be written; an application that only reads the model takes it.
            if (DslLocations.running() && enumeration.get(ConstantParam.PROPERTY_FIELDS) == null) {
                problems.add(new Finding(
                        at,
                        name(at) + " has no fields: - name what its constants hold, fields: with code: string(20)"
                                + " under it"));
            }
            fields(at, enumeration, ConstantParam.PROPERTY_FIELDS);
            constants(at, enumeration);
        }
    }

    @SuppressWarnings("unchecked")
    private void constants(List<String> of, Map<?, ?> enumeration) {
        String expected = "one line a constant, OPEN: OP, Open";
        Map<?, ?> constants = map(of, enumeration, ConstantParam.PROPERTY_ENUM, expected);
        if (constants == null) return;
        for (Map.Entry<?, ?> c : constants.entrySet()) {
            List<String> at = and(of, ConstantParam.PROPERTY_ENUM, c.getKey());
            Object value = c.getValue();
            if (value == null || value instanceof String) continue;
            // OPEN: 1 for a field code: int - the text of the line, so that 01 stays 01.
            String written = isValue(value) ? DslLocations.textAt(file, at.toArray(new String[0])) : null;
            if (written == null) {
                problems.add(new Finding(
                        at,
                        name(at) + " is " + kind(value) + " - write its values on one line, " + c.getKey()
                                + ": OP, Open"));
            } else {
                ((Map.Entry<Object, Object>) c).setValue(written);
            }
        }
    }

    private void ports(Map<?, ?> content) {
        String expected = "meta: and methods: under it";
        for (Map.Entry<?, ?> e : entries(content, ConstantParam.KEYNAME_PORT, expected)) {
            List<String> at = keys(ConstantParam.KEYNAME_PORT, e.getKey());
            Map<?, ?> port = entry(at, e.getValue(), expected);
            if (port == null) continue;
            meta(at, port);
            text(at, port, ConstantParam.PROPERTY_DESC, "\"...\"");
            Map<?, ?> methods = map(
                    at,
                    port,
                    ConstantParam.PROPERTY_METHODS,
                    "each method by its name, with params: and return: under it");
            if (methods == null) continue;
            for (Map.Entry<?, ?> m : methods.entrySet()) {
                List<String> method = and(at, ConstantParam.PROPERTY_METHODS, m.getKey());
                Map<?, ?> body = entry(method, m.getValue(), "params: and return: under it");
                if (body == null) continue;
                meta(method, body);
                text(method, body, ConstantParam.PROPERTY_DESC, "\"...\"");
                method(method, body);
            }
        }
    }

    private void repositories(Map<?, ?> content) {
        String expected = "methods: under it";
        for (Map.Entry<?, ?> e : entries(content, ConstantParam.KEYNAME_REPOSITORY, expected)) {
            List<String> at = keys(ConstantParam.KEYNAME_REPOSITORY, e.getKey());
            Map<?, ?> repository = entry(at, e.getValue(), expected);
            if (repository == null) continue;
            meta(at, repository);
            text(at, repository, ConstantParam.PROPERTY_DESC, "\"...\"");
            queries(at, repository);
            String key = ConstantParam.PROPERTY_METHODS;
            Object methods = repository.get(key);
            if (methods != null && !(methods instanceof List)) {
                leftOut(and(at, key), key + ": of " + name(at), methods, "a list, - id: findByName");
            }
        }
    }

    /** What the loader of metrics: does not say itself. */
    private void metrics(Map<?, ?> content) {
        String section = ConstantParam.KEYNAME_METRICS;
        Object metrics = content.get(section);
        if (metrics == null) content.remove(section);
        if (!(metrics instanceof Map)) return;
        for (Map.Entry<?, ?> metric : ((Map<?, ?>) metrics).entrySet()) {
            if (metric.getValue() != null) continue;
            leftOut(keys(section, metric.getKey()), "metric " + metric.getKey(), null, "an aggregate, count(Order)");
        }
    }

    /** The queries of an entity: a list, each a map with its id. */
    private void queries(List<String> of, Map<?, ?> body) {
        Object methods = body.get(ConstantParam.PROPERTY_METHODS);
        if (!(methods instanceof List)) return;
        int i = 0;
        for (Object method : (List<?>) methods) {
            List<String> at = and(of, ConstantParam.PROPERTY_METHODS, i++);
            if (method instanceof Map) {
                method(at, (Map<?, ?>) method);
            } else {
                problems.add(new Finding(
                        at,
                        name(at) + " is " + kind(method)
                                + " - write \"- id: findByName\", with params: and return: under it"));
            }
        }
    }

    /** What a method of a port or a repository says, each a text; its parameters are fields. */
    private void method(List<String> at, Map<?, ?> method) {
        for (String key : new String[] {"id", "name", "query", "return", "input"}) {
            Object value = method.get(key);
            if (value instanceof Map || value instanceof List) {
                problems.add(new Finding(
                        and(at, key),
                        key + ": of " + name(at) + " is " + kind(value) + " - write it as text on one line"));
            }
        }
        if (method.get("params") instanceof Map) fields(at, method, "params");
    }

    /** Commands and lifecycles that are not maps: the entity is loaded without them. */
    private void commands(List<String> of, Map<?, ?> entity) {
        String key = EntityModelLoader.PROPERTY_COMMANDS;
        Object commands = entity.get(key);
        if (commands == null) return;
        if (!(commands instanceof Map)) {
            leftOut(and(of, key), key + ": of " + name(of), commands, "each command by its name, ship:");
            return;
        }
        for (Map.Entry<?, ?> c : ((Map<?, ?>) commands).entrySet()) {
            List<String> at = and(of, key, c.getKey());
            if (c.getValue() instanceof Map) fields(of, (Map<?, ?>) commands, String.valueOf(c.getKey()), at);
            else if (c.getValue() != null) {
                leftOut(at, "the parameters of " + name(at), c.getValue(), "each by its name, to: string(30)");
            }
        }
    }

    private void states(List<String> of, Map<?, ?> entity) {
        String key = EntityModelLoader.PROPERTY_STATES;
        Object states = entity.get(key);
        if (states == null) return;
        if (!(states instanceof Map)) {
            leftOut(and(of, key), key + ": of " + name(of), states, "the field that has the lifecycle, status:");
            return;
        }
        for (Map.Entry<?, ?> s : ((Map<?, ?>) states).entrySet()) {
            List<String> at = and(of, key, s.getKey());
            if (!(s.getValue() instanceof Map)) {
                leftOut(at, "the lifecycle of " + name(at), s.getValue(), "initial: and the moves under it");
                continue;
            }
            for (Map.Entry<?, ?> move : ((Map<?, ?>) s.getValue()).entrySet()) {
                if (move.getValue() == null) {
                    List<String> moved = and(at, move.getKey());
                    leftOut(moved, name(moved), null, "the states it moves between, PLACED -> SHIPPED");
                }
            }
        }
    }

    // ---- what a place holds ---------------------------------------------------------

    /** The entries of a section, none when it has none or is not written by name. */
    private Iterable<? extends Map.Entry<?, ?>> entries(Map<?, ?> content, String section, String expected) {
        List<Map.Entry<?, ?>> none = new ArrayList<Map.Entry<?, ?>>();
        if (!content.containsKey(section)) return none;
        Object value = content.get(section);
        if (value == null) {
            content.remove(section);
            return none;
        }
        if (value instanceof Map) return ((Map<?, ?>) value).entrySet();
        problems.add(new Finding(
                keys(section), section + ": is " + kind(value) + " - write each entry by its name, with " + expected));
        return none;
    }

    /** The body of a named entry, or null after saying what it is. */
    private Map<?, ?> entry(List<String> at, Object value, String expected) {
        if (value instanceof Map) return (Map<?, ?>) value;
        problems.add(new Finding(
                at,
                name(at) + (value == null ? " has nothing under it" : " is " + kind(value)) + " - write " + expected));
        return null;
    }

    private Map<?, ?> map(List<String> of, Map<?, ?> body, String key, String expected) {
        Object value = body.get(key);
        if (value == null || value instanceof Map) return (Map<?, ?>) value;
        problems.add(
                new Finding(and(of, key), key + ": of " + name(of) + " is " + kind(value) + " - write " + expected));
        return null;
    }

    private void fields(List<String> of, Map<?, ?> body, String key) {
        fields(of, body, key, and(of, key));
    }

    private void fields(List<String> of, Map<?, ?> body, String key, List<String> at) {
        Map<?, ?> fields = map(of, body, key, "each one by its name, name: string(30)");
        if (fields == null) return;
        for (Map.Entry<?, ?> f : fields.entrySet()) {
            Object line = f.getValue();
            // The type is what stands before the first blank.
            if (line instanceof String && !((String) line).isEmpty() && ((String) line).charAt(0) != ' ') continue;
            List<String> field = and(at, f.getKey());
            problems.add(new Finding(
                    field,
                    name(field)
                            + (line == null || line instanceof String ? " has no type" : " is " + kind(line))
                            + " - write "
                            + FIELD));
        }
    }

    /** meta: of an entity or a DTO, desc: of anything: one line of text. */
    private void text(List<String> of, Map<?, ?> body, String key, String example) {
        Object value = body.get(key);
        if (value == null) return;
        boolean empty = value instanceof String && ((String) value).trim().isEmpty();
        if (value instanceof String && (!empty || ConstantParam.PROPERTY_DESC.equals(key))) return;
        problems.add(new Finding(
                and(of, key),
                key + ": of " + name(of) + " is " + (empty ? "empty" : kind(value))
                        + " - write it as text on one line, " + key + ": " + example));
    }

    /** meta: of the others, which may also be a map of its words. */
    private void meta(List<String> of, Map<?, ?> body) {
        if (!(body.get(ConstantParam.PROPERTY_META) instanceof Map)) {
            text(of, body, ConstantParam.PROPERTY_META, of.get(0).equals("enumeration") ? "enum" : "...");
        }
    }

    private void leftOut(List<String> at, String what, Object value, String expected) {
        warnings.add(new Finding(
                at,
                what + (value == null ? " has nothing after it" : " is " + kind(value)) + ", so it is left out - write "
                        + expected));
    }

    private static boolean isValue(Object value) {
        return value instanceof Number || value instanceof Boolean;
    }

    static String kind(Object value) {
        if (value == null) return "nothing";
        if (value instanceof Map) return "a map";
        if (value instanceof List) return "a list";
        if (value instanceof Number) return "a number";
        // YAML reads yes, no, on and off as one too.
        return value instanceof Boolean ? "true or false to YAML" : "text";
    }

    // ---- the place ------------------------------------------------------------------

    private static List<String> keys(Object... keys) {
        return and(new ArrayList<String>(), keys);
    }

    private static List<String> and(List<String> keys, Object... more) {
        List<String> out = new ArrayList<String>(keys);
        for (Object key : more) out.add(String.valueOf(key).trim());
        return out;
    }

    /** What a sentence calls the place: Club, Club.name, Club.rename.to - the names without the words of the DSL. */
    private static String name(List<String> at) {
        List<String> names = new ArrayList<String>();
        for (int i = 1; i < at.size(); i++) {
            String key = at.get(i);
            // The queries of a repository are a list: the first is methods[1].
            if (i == 3 && key.matches("\\d+") && at.get(2).equals(ConstantParam.PROPERTY_METHODS)) {
                key = ConstantParam.PROPERTY_METHODS + "[" + (Integer.parseInt(key) + 1) + "]";
            }
            if (i != 2 && !key.equals("params")) names.add(key);
        }
        return String.join(".", names);
    }
}
