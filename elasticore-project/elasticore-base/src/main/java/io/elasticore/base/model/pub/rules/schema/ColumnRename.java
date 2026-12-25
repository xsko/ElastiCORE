package io.elasticore.base.model.pub.rules.schema;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A field whose column the generator calls otherwise now, in the tables its entity's rows lie in - or one that keeps its
 * column beside such a field of another entity in the same table: then the two names are the same.
 *
 * It is marked on the table (Table.renamed), and the state a migration leaves keeps the marks: a column named rank may be
 * the field rank's, as an earlier release kept it, or the field role's, as this one does, and the names alone do not say.
 */
public final class ColumnRename {

    private final String entity;
    private final String was;
    private final String now;
    private final Set<String> tables;

    /** {@code tables}: the entity, and those above it in whose table its rows lie too. */
    public ColumnRename(String entity, String was, String now, Collection<String> tables) {
        this.entity = entity;
        this.was = was;
        this.now = now;
        this.tables = new LinkedHashSet<String>(tables);
    }

    /** Says on a table of the model what the field's column was called before. */
    public void mark(Table t) {
        if (t.entity() != null && tables.contains(t.entity()) && t.column(now) != null)
            t.renamed(entity + "." + was, now);
    }

    /** What makes the columns of a table of the state those of the model. */
    static final class Plan {

        /** The columns that are renamed: {name, name before}. */
        final Map<String, String> renames = new LinkedHashMap<String, String>();

        /**
         * The columns that take the values of another in the rows of some entities, since the rows of others have theirs
         * there still: by the entity, {name, the one it is copied from}.
         */
        final Map<String, Map<String, String>> copies = new LinkedHashMap<String, Map<String, String>>();
    }

    /** The renames alone: {name, name before}. */
    public static Map<String, String> due(Table state, Table model) {
        return plan(state, model).renames;
    }

    static Plan plan(Table state, Table model) {
        // Who has its values in a column of the state, by the column they go to.
        Map<String, Map<String, Set<String>>> users = new LinkedHashMap<String, Map<String, Set<String>>>();
        for (Map.Entry<String, String> mark : model.renamed().entrySet()) {
            String from = columnThen(state, model, mark.getKey(), mark.getValue());
            if (from == null) continue;
            if (!users.containsKey(from)) users.put(from, new LinkedHashMap<String, Set<String>>());
            Map<String, Set<String>> to = users.get(from);
            if (!to.containsKey(mark.getValue())) to.put(mark.getValue(), new LinkedHashSet<String>());
            to.get(mark.getValue()).add(entityOf(mark.getKey()));
        }
        Plan out = new Plan();
        for (Map.Entry<String, Map<String, Set<String>>> from : users.entrySet()) {
            String to = from.getValue().keySet().iterator().next();
            if (from.getValue().size() == 1 && !to.equals(from.getKey()) && !out.renames.containsKey(to))
                out.renames.put(to, from.getKey());
        }
        // A name is free for a rename when no one stays with it. Each one that is not takes another's from it.
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String to : new ArrayList<String>(out.renames.keySet())) {
                if (users.containsKey(to) && !out.renames.containsValue(to)) {
                    out.renames.remove(to);
                    changed = true;
                }
            }
        }
        for (Map.Entry<String, Map<String, Set<String>>> from : users.entrySet()) {
            for (Map.Entry<String, Set<String>> to : from.getValue().entrySet()) {
                if (to.getKey().equals(from.getKey()) || from.getKey().equals(out.renames.get(to.getKey()))) continue;
                for (String entity : to.getValue()) {
                    if (!out.copies.containsKey(entity)) out.copies.put(entity, new LinkedHashMap<String, String>());
                    out.copies.get(entity).put(to.getKey(), from.getKey());
                }
            }
        }
        return out;
    }

    /**
     * The column of the state a field has its values in, when they are the model's to keep: null for a field the state
     * has another column of already, by the DSL's change, and for one it has none of. A column of the key is left to
     * change by hand, and one of another type or length held something else: a field that is gone.
     */
    private static String columnThen(Table state, Table model, String field, String now) {
        String was = field.substring(field.lastIndexOf('.') + 1);
        String then = state.renamed().get(field);
        if (then != null && !then.equals(was)) return then.equals(now) ? now : null;
        String others = entityOf(field) + ".";
        for (Map.Entry<String, String> mark : state.renamed().entrySet()) {
            // The column is another field's of the entity, which got the name before.
            if (!mark.getKey().equals(field) && mark.getKey().startsWith(others) && mark.getValue().equals(was))
                return null;
        }
        Column had = state.column(was);
        if (had == null || state.primaryKey().contains(was)) return null;
        return was.equals(now) || had.sameStorage(model.column(now)) ? was : null;
    }

    private static String entityOf(String field) {
        return field.substring(0, field.lastIndexOf('.'));
    }

    /**
     * The renames in an order that runs, {from, to}: a name is taken once the column that has it is gone from it - the end
     * of a chain first. Two that change places go over a name in between, and so does a column of the state that has one
     * of the names and is in the model no more.
     *
     * @param due the names, each with the one before
     * @param columns the table's as they are
     * @param reserved names no column goes over
     */
    static List<String[]> steps(Map<String, String> due, Collection<String> columns, Collection<String> reserved) {
        List<String[]> out = new ArrayList<String[]>();
        Map<String, String> left = new LinkedHashMap<String, String>(due);
        Set<String> there = new HashSet<String>(columns);
        while (!left.isEmpty()) {
            String free = null;
            for (String name : left.keySet()) if (free == null && !there.contains(name)) free = name;
            String from;
            String to;
            if (free != null) {
                from = left.remove(free);
                to = free;
            } else {
                from = left.keySet().iterator().next();
                to = between(from, there, reserved);
                for (Map.Entry<String, String> en : left.entrySet()) if (en.getValue().equals(from)) en.setValue(to);
            }
            out.add(new String[] {from, to});
            there.remove(from);
            there.add(to);
        }
        return out;
    }

    private static String between(String name, Set<String> there, Collection<String> reserved) {
        String end = name.equals(name.toUpperCase(Locale.ROOT)) ? "_WAS" : "_was";
        // PostgreSQL cuts a name at 63.
        String out = (name.length() > 55 ? name.substring(0, 55) : name) + end;
        while (there.contains(out) || reserved.contains(out)) out += "_";
        return out;
    }
}
