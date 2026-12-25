package io.elasticore.base.model.pub.rules;

import java.util.ArrayList;
import java.util.List;

/**
 * A reference a value object of an entity holds, {@code home.cell} of a Store: the values on the way to it, the class of
 * the row it names and the row's key. A rule writes from it what reads the reference in an entity at hand.
 */
public final class ValueReference {

    /** A value on the way, from the entity's own field on. */
    public static final class Step {
        public final String field;
        /** The class of the value, by its full name. */
        public final String type;

        public final boolean list;

        public Step(String field, String type, boolean list) {
            this.field = field;
            this.type = type;
            this.list = list;
        }
    }

    private final List<Step> way;
    private final String field;
    private final String type;
    private final List<String> keys;
    private final String keyClass;
    private final String held;

    /**
     * @param type the class of the row, by its full name
     * @param keys the fields of its key
     * @param keyClass the class of them together, by its full name; null for a key of one field
     */
    public ValueReference(List<Step> way, String field, String type, List<String> keys, String keyClass) {
        this(way, field, type, keys, keyClass, field);
    }

    private ValueReference(List<Step> way, String field, String type, List<String> keys, String keyClass, String held) {
        this.held = held;
        this.way = new ArrayList<Step>(way);
        this.field = field;
        this.type = type;
        this.keys = new ArrayList<String>(keys);
        this.keyClass = keyClass;
    }

    /** The same reference where another field of the value holds its key ({@code @joinBy}): that one is read. */
    public ValueReference heldBy(String other) {
        return new ValueReference(way, field, type, keys, keyClass, other);
    }

    /** Whether another field of the value holds the key. */
    public boolean joined() {
        return !held.equals(field);
    }

    /** The way from the entity to the reference, {@code home.cell}. */
    public String path() {
        return pathTo(field);
    }

    /** The way to the field that is read, {@code home.cellNo}. */
    public String heldPath() {
        return pathTo(held);
    }

    private String pathTo(String last) {
        StringBuilder path = new StringBuilder();
        for (Step step : way) path.append(step.field).append('.');
        return path.append(last).toString();
    }

    /** The class of the row, by its full name. */
    public String type() {
        return type;
    }

    /** The class of the row without its package. */
    public String simpleType() {
        return type.substring(type.lastIndexOf('.') + 1);
    }

    /** The fields of the row's key. */
    public List<String> keys() {
        return keys;
    }

    /** The key of the row {@code at}, as the store takes it: its field, or a new instance of the key class. */
    public String keyOf(Syntax syntax, String at) {
        List<String> values = new ArrayList<String>();
        for (String key : keys) values.add(syntax.getter(at, key));
        return keyClass == null ? values.get(0) : syntax.newInstance(keyClass, String.join(", ", values));
    }

    /**
     * Source that hands the reference to a call, for a method of the entity.
     *
     * @param call the statement, with {@code %s} where the reference is read
     */
    public List<String> read(Syntax syntax, String call) {
        return read(syntax, call, null);
    }

    /**
     * The same of an entity whose field holds the value: a field the entity takes over from an @abstract class is
     * private there, so Java reads it through its accessor.
     */
    public List<String> read(Syntax syntax, String call, EntitySpec e) {
        return syntax == Syntax.KOTLIN ? kotlin(call, e) : java(call, e);
    }

    /** The first field the entity reads, as the entity's class reads it. */
    private static String first(Step step, EntitySpec e, Syntax syntax) {
        if (e == null) return null;
        for (FieldSpec f : e.allFields()) {
            if (f.name().equals(step.field)) return e.held(f, syntax == Syntax.KOTLIN);
        }
        return null;
    }

    /** {@code if (this.home != null && this.home.getStop() != null) call(this.home.getStop().getCell())}. */
    private List<String> java(String call, EntitySpec e) {
        StringBuilder open = new StringBuilder();
        StringBuilder there = new StringBuilder();
        String at = "this";
        int lists = 0;
        boolean first = true;
        for (Step step : way) {
            String via = first ? first(step, e, Syntax.JAVA) : null;
            at = via != null ? via : at.equals("this") ? "this." + step.field : Syntax.JAVA.getter(at, step.field);
            first = false;
            there.append(there.length() == 0 ? "" : " && ").append(at).append(" != null");
            if (!step.list) continue;
            String one = "one" + (++lists == 1 ? "" : String.valueOf(lists));
            open.append("if (").append(there).append(") for (");
            open.append(step.type)
                    .append(' ')
                    .append(one)
                    .append(" : ")
                    .append(at)
                    .append(") ");
            at = one;
            there.setLength(0);
            there.append(one).append(" != null");
        }
        List<String> lines = new ArrayList<String>();
        lines.add(open + "if (" + there + ")");
        for (String line : String.format(call, Syntax.JAVA.getter(at, held)).split("\n", -1)) lines.add("    " + line);
        return lines;
    }

    /** {@code call(this.home?.stop?.cell)}, within a {@code forEach} for a list on the way. */
    private List<String> kotlin(String call, EntitySpec e) {
        List<String> lines = new ArrayList<String>();
        String at = "this";
        int lists = 0;
        boolean first = true;
        for (Step step : way) {
            String via = first ? first(step, e, Syntax.KOTLIN) : null;
            at = via != null ? via : Syntax.KOTLIN.getter(at, step.field);
            first = false;
            if (!step.list) continue;
            String one = "one" + (++lists == 1 ? "" : String.valueOf(lists));
            lines.add(indent(lists - 1) + at + "?.filterNotNull()?.forEach { " + one + " ->");
            at = one;
        }
        for (String line : String.format(call, Syntax.KOTLIN.getter(at, held)).split("\n", -1))
            lines.add(indent(lists) + line);
        for (int i = lists; i > 0; i--) lines.add(indent(i - 1) + "}");
        return lines;
    }

    private static String indent(int times) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < times; i++) out.append("    ");
        return out.toString();
    }
}
