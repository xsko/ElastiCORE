package io.elasticore.base.model.pub.rules.verify;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * A model made at random, and by a rule of its own the column of each of its fields: one entity, Member, with fields of
 * its own, of an @abstract parent and of value objects - plain, behind a prefix, inherited by the value, a value in a
 * value. The names the DSL gives come from the other fields too, so that two fields may have changed places.
 *
 * The rule, as the annotation guide has it: @column, @col and @db name the column; without one it is the field's name;
 * behind @embedded(prefix) it is the prefix and the field's name, whatever its @column says.
 */
final class ColumnModel {

    /** The enumerations, of each way to be stored: a code of letters, a number, the place in the list. */
    private static final String ENUMS = String.join(
            "\n",
            "enumeration:",
            "  Role:",
            "    meta: enum @db(code)",
            "    fields:",
            "      code: string(5)",
            "      label: string(20)",
            "    enum:",
            "      ADMIN: AD,admin",
            "      USER: US,user",
            "  Kind:",
            "    meta: enum",
            "    fields:",
            "      label: string(20)",
            "    enum:",
            "      X: x",
            "      Y: y",
            "  Level:",
            "    meta: enum @db(no)",
            "    fields:",
            "      no: int",
            "      label: string(20)",
            "    enum:",
            "      LOW: 1,low",
            "      HIGH: 2,high",
            "");

    private static final String[] NAMES = {"role", "kind", "level", "gradeCode", "state", "note", "label", "total"};
    private static final String[] WORDS = {
        "ROLE_CD", "KindCd", "lvl", "GRADE", "status_cd", "remark", "TXT", "typeCd", "x_cd"
    };

    static final class Field {
        final String name;
        String type;
        /** column, col or db, and the name it gives; null without one. */
        String word;

        String given;
        boolean byName;
        boolean unique;
        boolean search;

        /** Of the field a relation is read through: whether it is required, and whether it has a label. */
        boolean must;

        boolean label;

        Field(String name) {
            this.name = name;
        }

        Field(Field o) {
            this(o.name);
            type = o.type;
            word = o.word;
            given = o.given;
            byName = o.byName;
            unique = o.unique;
            search = o.search;
            must = o.must;
            label = o.label;
        }

        boolean enumeration() {
            return !type.startsWith("string") && !type.equals("long");
        }

        String column() {
            return WrittenColumns.snake(given == null ? name : given);
        }

        private String line() {
            return "      " + name + ": " + type + (must ? "!" : "")
                    + (given == null ? "" : " @" + word + "(" + given + ")")
                    + (byName ? " @jpa:Enumerated(STRING)" : "") + (unique ? " @unique" : "")
                    + (search ? " @search(eq)" : "") + (label ? " -- of the field" : "") + "\n";
        }
    }

    /** A relation read through one of the entity's own fields (@joinBy): the two lines are in one column. */
    private static final class Reference {
        String by;
        boolean before;
        boolean must;
        boolean one;
        boolean label;

        /** Of the related key, where the field is a text: seldom that of the field. */
        int length;

        Reference() {}

        Reference(Reference o) {
            by = o.by;
            before = o.before;
            must = o.must;
            one = o.one;
            label = o.label;
            length = o.length;
        }

        String line(boolean text) {
            return "      held: " + (text ? "Card" : "Num") + (must ? "!" : "") + (one ? " @OneToOne" : " @ManyToOne")
                    + " @joinBy(" + by + ")" + (label ? " -- of the relation" : "") + "\n";
        }
    }

    private Reference held;

    final String mode;

    /** The entity's own fields, its parent's, the value object's, those the value inherits, and the value's in the value. */
    private final List<Field> own = new ArrayList<Field>();

    private final List<Field> parent = new ArrayList<Field>();
    private final List<Field> value = new ArrayList<Field>();
    private final List<Field> valueParent = new ArrayList<Field>();
    private final List<Field> inner = new ArrayList<Field>();

    /** The entity's fields of the value's type, with the prefix of each ("" for none). */
    private final Map<String, String> places = new LinkedHashMap<String, String>();

    private String innerPrefix = "";

    /** What each @Index of the entity says: the name of a column, or of an enumeration field as before 3.1. */
    private final List<String> indexes = new ArrayList<String>();

    private ColumnModel(String mode) {
        this.mode = mode;
    }

    private ColumnModel(ColumnModel o) {
        this(o.mode);
        copy(o.own, own);
        copy(o.parent, parent);
        copy(o.value, value);
        copy(o.valueParent, valueParent);
        copy(o.inner, inner);
        places.putAll(o.places);
        innerPrefix = o.innerPrefix;
        indexes.addAll(o.indexes);
        held = o.held == null ? null : new Reference(o.held);
    }

    private static void copy(List<Field> from, List<Field> to) {
        for (Field f : from) to.add(new Field(f));
    }

    // ---- made at random --------------------------------------------------------------

    static ColumnModel random(Random r, String mode) {
        while (true) {
            ColumnModel m = draw(r, mode);
            if (m.legal()) return m;
        }
    }

    private static ColumnModel draw(Random r, String mode) {
        ColumnModel m = new ColumnModel(mode);
        List<String> names = new ArrayList<String>();
        Collections.addAll(names, NAMES);
        Collections.shuffle(names, r);
        boolean jpa = mode.equals("jpa");
        fields(r, m.own, names, 1 + r.nextInt(3), jpa);
        fields(r, m.parent, names, r.nextInt(3), jpa);
        if (r.nextInt(10) < 7) {
            fields(r, m.value, names, 1 + r.nextInt(2), jpa);
            if (r.nextInt(3) == 0) fields(r, m.valueParent, names, 1, jpa);
            m.places.put("home", r.nextBoolean() ? "" : "home");
            if (r.nextInt(5) < 2) m.places.put("second", "sec");
            // MyBatis stops the build at a value in a value.
            if (jpa && r.nextInt(5) < 2) {
                fields(r, m.inner, names, 1, jpa);
                m.innerPrefix = r.nextBoolean() ? "" : "in";
            }
        }
        List<String> words = new ArrayList<String>();
        Collections.addAll(words, WORDS);
        // The other fields' names, as they are and as they are written in SQL.
        for (Field f : m.all()) words.add(r.nextBoolean() ? f.name : WrittenColumns.snake(f.name));
        Collections.shuffle(words, r);
        for (Field f : m.all()) {
            if (r.nextInt(5) < 2) continue;
            f.word = new String[] {"column", "col", "db"}[r.nextInt(3)];
            f.given = words.remove(0);
        }
        List<Field> plain = new ArrayList<Field>(m.own);
        plain.addAll(m.parent);
        // Two that change places, or a chain: role @column(kind) beside kind @column(role).
        if (plain.size() > 1 && r.nextInt(3) == 0) {
            Collections.shuffle(plain, r);
            Field a = plain.get(0);
            Field b = plain.get(1);
            a.word = "column";
            a.given = b.name;
            b.word = "column";
            b.given = r.nextBoolean() ? a.name : words.remove(0);
        }
        Collections.shuffle(plain, r);
        for (Field f : plain.subList(0, Math.min(plain.size(), r.nextInt(3)))) {
            m.indexes.add(
                    f.given == null
                            ? WrittenColumns.snake(f.name)
                            : r.nextBoolean() && f.enumeration() ? f.name : f.given);
        }
        if (r.nextBoolean()) m.hold(r);
        return m;
    }

    /** A relation through one of the entity's own fields, where one can hold a key. */
    private void hold(Random r) {
        List<Field> keys = new ArrayList<Field>();
        for (Field f : own) if (!f.enumeration()) keys.add(f);
        if (keys.isEmpty()) return;
        Field by = keys.get(r.nextInt(keys.size()));
        by.must = r.nextInt(3) == 0;
        by.label = r.nextBoolean();
        held = new Reference();
        held.by = by.name;
        held.before = r.nextBoolean();
        held.must = r.nextInt(3) == 0;
        held.one = r.nextInt(4) == 0;
        held.label = r.nextBoolean();
        held.length = 10 + r.nextInt(30);
    }

    private Field heldBy() {
        for (Field f : own) if (held != null && f.name.equals(held.by) && !f.enumeration()) return f;
        return null;
    }

    private static void fields(Random r, List<Field> into, List<String> names, int n, boolean jpa) {
        for (int i = 0; i < n && !names.isEmpty(); i++) {
            Field f = new Field(names.remove(0));
            // Each string of a length of its own, so that the database tells one from the other.
            f.type =
                    new String[] {"Role", "Kind", "Level", "string(" + (20 + names.size()) + ")", "long"}[r.nextInt(5)];
            f.byName = f.type.equals("Kind") && r.nextInt(5) < 2 && jpa;
            f.unique = r.nextInt(7) == 0;
            f.search = r.nextInt(3) == 0;
            into.add(f);
        }
    }

    /** Two fields of one column are another matter: the generator says so, or should. */
    private boolean legal() {
        List<String> columns = new ArrayList<String>(columns().values());
        if (own.isEmpty() || new HashSet<String>(columns).size() != columns.size()) return false;
        return true;
    }

    // ---- what is expected ------------------------------------------------------------

    /** The column of each field, by its path from the entity: home.inner.role. */
    Map<String, String> columns() {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Field> f : paths().entrySet()) {
            String prefix = prefix(f.getKey());
            out.put(
                    f.getKey(),
                    prefix.isEmpty() ? f.getValue().column() : prefix + "_" + WrittenColumns.snake(f.getValue().name));
        }
        return out;
    }

    /** The type each column has on H2, as INFORMATION_SCHEMA writes it; null for an enumeration kept by its name. */
    Map<String, String> types() {
        Map<String, String> columns = columns();
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Field> f : paths().entrySet()) {
            Field field = f.getValue();
            String type;
            if (field.type.startsWith("string(")) type = "CHARACTER VARYING" + field.type.substring("string".length());
            else if (field.type.equals("long")) type = "BIGINT";
            else if (field.type.equals("Role")) type = "CHARACTER VARYING(5)";
            // MyBatis writes a code as text, whatever it is made of: the env guide's table of column types.
            else if (field.type.equals("Level")) type = mode.equals("jpa") ? "INTEGER" : "CHARACTER VARYING(50)";
            else type = null;
            out.put(columns.get(f.getKey()), type);
        }
        return out;
    }

    /** The columns that may not be empty: as the field that writes one says, whatever a relation read through it does. */
    Set<String> required() {
        Set<String> out = new HashSet<String>();
        for (Field f : own) if (f.must) out.add(f.column());
        return out;
    }

    /** What each column holds: the label of its field, else of the relation read through it. */
    Map<String, String> labels() {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (held != null && held.label) out.put(heldBy().column(), "of the relation");
        for (Field f : own) if (f.label) out.put(f.column(), "of the field");
        return out;
    }

    /** The column each @Index is on: a name another column of the table has stays that column's. */
    List<String> indexed() {
        List<String> out = new ArrayList<String>();
        Map<String, String> columns = columns();
        for (String index : indexes) {
            String name = WrittenColumns.snake(index);
            out.add(columns.containsValue(name) ? name : columns.get(index));
        }
        for (Map.Entry<String, Field> f : paths().entrySet()) {
            if (f.getValue().unique && !f.getKey().contains(".")) out.add(columns.get(f.getKey()));
        }
        if (held != null && held.one) out.add(heldBy().column());
        return out;
    }

    /** What the indexes say. */
    List<String> indexes() {
        return new ArrayList<String>(indexes);
    }

    private Map<String, Field> paths() {
        Map<String, Field> out = new LinkedHashMap<String, Field>();
        for (Field f : parent) out.put(f.name, f);
        for (Field f : own) out.put(f.name, f);
        for (String place : places.keySet()) {
            for (Field f : valueParent) out.put(place + "." + f.name, f);
            for (Field f : value) out.put(place + "." + f.name, f);
            for (Field f : inner) out.put(place + ".inner." + f.name, f);
        }
        return out;
    }

    private String prefix(String path) {
        String place = path.contains(".") ? places.get(path.substring(0, path.indexOf('.'))) : "";
        if (!path.contains(".inner.") || innerPrefix.isEmpty()) return place;
        return place.isEmpty() ? innerPrefix : place + "_" + innerPrefix;
    }

    // ---- as DSL ----------------------------------------------------------------------

    /**
     * The model's YAML.
     *
     * @param n put behind the name of every type, so that several models are domains of one project
     */
    String yaml(Object n, boolean aggregate) {
        StringBuilder out = new StringBuilder(ENUMS + "entity:\n");
        type(out, "Inner", "@embeddable @dto", inner);
        type(out, "Spot", "@abstract", valueParent);
        type(out, "Place", "@embeddable @dto" + (valueParent.isEmpty() ? "" : " @extend(Spot)"), value);
        if (!inner.isEmpty()) out.append("      inner: Inner ").append(embedded(innerPrefix));
        type(out, "Base", "@abstract", parent);
        StringBuilder meta = new StringBuilder(aggregate ? "@root @editable " : "");
        meta.append("@dto @expose(20)").append(parent.isEmpty() ? "" : " @extend(Base)");
        for (String index : indexes)
            meta.append(" @Index(columnList=\"").append(index).append("\")");
        Field id = new Field("memberId");
        id.type = "long @id @sequence";
        List<Field> fields = new ArrayList<Field>();
        fields.add(id);
        fields.addAll(own);
        if (held != null) {
            Field key = new Field(text() ? "cardNo" : "numId");
            key.type = text() ? "string(" + held.length + ") @id" : "long @id";
            type(out, text() ? "Card" : "Num", (aggregate ? "@root " : "") + "@dto", Arrays.asList(key));
        }
        type(out, "Member", meta.toString(), fields);
        if (held != null) {
            Field by = heldBy();
            int at = out.lastIndexOf(by.line());
            out.insert(held.before ? at : at + by.line().length(), held.line(text()));
        }
        for (Map.Entry<String, String> p : places.entrySet())
            out.append("      ").append(p.getKey()).append(": Place ").append(embedded(p.getValue()));
        return out.toString().replaceAll("\\b(Role|Kind|Level|Inner|Spot|Place|Base|Member|Card|Num)\\b", "$1" + n);
    }

    private boolean text() {
        return heldBy().type.startsWith("string");
    }

    private static String embedded(String prefix) {
        return prefix.isEmpty() ? "@embedded\n" : "@embedded(" + prefix + ")\n";
    }

    private static void type(StringBuilder out, String name, String meta, List<Field> fields) {
        if (fields.isEmpty()) return;
        out.append("  " + name + ":\n    meta: entity " + meta + "\n    fields:\n");
        for (Field f : fields) out.append(f.line());
    }

    // ---- made smaller, and changed ---------------------------------------------------

    /**
     * What can be taken out, each by a name: "field:role", "word:role". The same can be taken out of what a model was
     * before an edit.
     */
    Set<String> parts() {
        Set<String> out = new LinkedHashSet<String>();
        if (!places.isEmpty()) out.add("places:");
        for (String place : places.keySet()) out.add("place:" + place);
        for (Field f : all()) out.add("field:" + f.name);
        for (String index : indexes) out.add("index:" + index);
        if (!innerPrefix.isEmpty()) out.add("prefix:inner");
        for (Map.Entry<String, String> p : places.entrySet())
            if (!p.getValue().isEmpty()) out.add("prefix:" + p.getKey());
        for (Field f : all()) {
            if (f.given != null) out.add("word:" + f.name);
            if (f.byName) out.add("byName:" + f.name);
            if (f.unique) out.add("unique:" + f.name);
            if (f.search) out.add("search:" + f.name);
            if (f.must) out.add("must:" + f.name);
            if (f.label) out.add("label:" + f.name);
        }
        if (held != null) {
            out.add("held:");
            if (held.before) out.add("held:before");
            if (held.must) out.add("held:must");
            if (held.one) out.add("held:one");
            if (held.label) out.add("held:label");
        }
        return out;
    }

    /** This model without a part, or null where that is none: an entity has a field, a column one field. */
    ColumnModel without(String part) {
        ColumnModel m = new ColumnModel(this);
        String what = part.substring(0, part.indexOf(':'));
        String name = part.substring(part.indexOf(':') + 1);
        if (what.equals("places")) m.places.clear();
        if (what.equals("place")) m.places.remove(name);
        if (what.equals("index")) m.indexes.remove(name);
        if (what.equals("prefix") && name.equals("inner")) m.innerPrefix = "";
        else if (what.equals("prefix") && m.places.containsKey(name)) m.places.put(name, "");
        for (List<Field> of : m.lists()) {
            for (Field f : new ArrayList<Field>(of)) {
                if (!f.name.equals(name)) continue;
                if (what.equals("field")) of.remove(f);
                if (what.equals("word")) f.given = null;
                if (what.equals("byName")) f.byName = false;
                if (what.equals("unique")) f.unique = false;
                if (what.equals("search")) f.search = false;
                if (what.equals("must")) f.must = false;
                if (what.equals("label")) f.label = false;
            }
        }
        if (what.equals("held") && m.held != null) {
            if (name.isEmpty()) m.held = null;
            else if (name.equals("before")) m.held.before = false;
            else if (name.equals("must")) m.held.must = false;
            else if (name.equals("one")) m.held.one = false;
            else if (name.equals("label")) m.held.label = false;
        }
        return m.tidy().legal() ? m : null;
    }

    /** The models with one part less than this one, to find the smallest that still fails. */
    List<ColumnModel> smaller() {
        List<ColumnModel> out = new ArrayList<ColumnModel>();
        for (String part : parts()) {
            ColumnModel m = without(part);
            if (m != null) out.add(m);
        }
        return out;
    }

    /** Takes out what nothing holds any more: a value object without a place, an index on no column. */
    private ColumnModel tidy() {
        if (heldBy() == null) held = null;
        if (value.isEmpty()) places.clear();
        if (places.isEmpty()) for (List<Field> of : Arrays.asList(value, valueParent, inner)) of.clear();
        Map<String, String> columns = columns();
        for (String index : new ArrayList<String>(indexes)) {
            Field field = paths().get(index);
            if (!columns.containsValue(WrittenColumns.snake(index)) && (field == null || !field.enumeration()))
                indexes.remove(index);
        }
        return this;
    }

    /** This model after an edit, one a developer makes: another field, another name, a longer text, an index. */
    ColumnModel edited(Random r) {
        while (true) {
            ColumnModel m = new ColumnModel(this);
            m.edit(r);
            if (m.tidy().legal() && !m.yaml("", false).equals(yaml("", false))) return m;
        }
    }

    private void edit(Random r) {
        List<Field> all = all();
        Field f = all.get(r.nextInt(all.size()));
        int edit = r.nextInt(10);
        if (edit == 0 || edit == 1) {
            List<String> names = new ArrayList<String>();
            Collections.addAll(names, NAMES);
            for (Field there : all) names.remove(there.name);
            Collections.shuffle(names, r);
            fields(r, lists().get(r.nextInt(places.isEmpty() ? 2 : 3)), names, 1, mode.equals("jpa"));
        } else if (edit == 2) {
            for (List<Field> of : lists()) of.remove(f);
        } else if (edit == 3) {
            f.word = "column";
            f.given = r.nextInt(3) == 0 ? null : WORDS[r.nextInt(WORDS.length)];
        } else if (edit == 4) {
            if (f.type.startsWith("string("))
                f.type = "string(" + (30 + Integer.parseInt(f.type.replaceAll("\\D", ""))) + ")";
        } else if (edit == 5) {
            f.unique = !f.unique;
        } else if (edit == 6) {
            if (indexes.isEmpty()) indexes.add(f.given == null ? WrittenColumns.snake(f.name) : f.given);
            else indexes.remove(0);
        } else if (edit == 7) {
            // From the entity to its parent, or down from there; with what is said of the entity's own alone.
            f.must = false;
            f.label = false;
            if (own.remove(f)) parent.add(f);
            else if (parent.remove(f)) own.add(f);
        } else if (edit == 9) {
            // The two lines change places, or a relation comes.
            if (held == null) hold(r);
            else held.before = !held.before;
        } else if (!places.isEmpty()) {
            if (places.containsKey("second")) places.remove("second");
            else places.put("second", "sec");
        }
    }

    private List<List<Field>> lists() {
        return Arrays.asList(own, parent, value, valueParent, inner);
    }

    private List<Field> all() {
        List<Field> all = new ArrayList<Field>();
        for (List<Field> of : lists()) all.addAll(of);
        return all;
    }
}
