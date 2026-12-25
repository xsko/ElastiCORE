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
 * An enumeration field whose column has the name the DSL gives it since 3.1 and had the field's name before, in the tables
 * its entity's rows lie in - or a field of another entity in such a table that keeps a column of one of the names: then
 * the two are the same.
 *
 * The state of a history says once for all which of the two it is written with (Schema.enumColumns): one that does not say
 * it has every such column by the field's name, and the build that goes on from it makes them the model's, all at once.
 */
public final class ColumnRename {

    private final String entity;
    private final String field;
    private final String was;
    private final String now;
    private final Set<String> tables;
    private boolean fresh;

    /** Says that the last build did not have the field. */
    public ColumnRename fresh() {
        this.fresh = true;
        return this;
    }

    /** {@code tables}: the entity, and those above it in whose table its rows lie too. */
    public ColumnRename(String entity, String field, String was, String now, Collection<String> tables) {
        this.entity = entity;
        this.field = field;
        this.was = was;
        this.now = now;
        this.tables = new LinkedHashSet<String>(tables);
    }

    @Override
    public String toString() {
        return entity + "." + field;
    }

    /**
     * Says on a table of the model where the field's values were and are.
     *
     * @return whether the class the table was read off still has the field by the old name: it was not generated since,
     *     or its developer has it so. Then the values stay where they are.
     */
    public boolean mark(Table t) {
        if (t.entity() == null || !tables.contains(t.entity())) return false;
        Set<String> read = t.columnsOf(entity, field);
        boolean behind = !was.equals(now) && read != null && !read.contains(now) && read.contains(was);
        String name = behind ? was : now;
        if (t.column(name) != null) t.moved(entity, was, name, fresh);
        return behind;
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

        /** The columns of the state whose values a new one cannot take: {the one before, the new one}. */
        final Map<String, String> left = new LinkedHashMap<String, String>();
    }

    /** The renames alone, {name, name before}: none from a state that has the names of the DSL. */
    public static Map<String, String> due(Schema state, Table had, Table model) {
        return state.enumColumns() ? new LinkedHashMap<String, String>() : plan(had, model).renames;
    }

    static Plan plan(Table state, Table model) {
        Plan out = new Plan();
        // Who has its values in a column of the state, by the column they go to.
        Map<String, Map<String, Set<String>>> users = new LinkedHashMap<String, Map<String, Set<String>>>();
        for (Table.Move move : model.moves()) {
            // A field that is new had no column: the one of its name was another's.
            if (move.fresh) continue;
            Column had = state.column(move.was);
            // One of the key is left to change by hand.
            if (had == null || state.primaryKey().contains(move.was)) continue;
            // Another kind of value was something else's: a field that is gone.
            if (had.type != model.column(move.now).type) {
                out.left.put(move.was, move.now);
                continue;
            }
            if (!users.containsKey(move.was)) users.put(move.was, new LinkedHashMap<String, Set<String>>());
            Map<String, Set<String>> to = users.get(move.was);
            if (!to.containsKey(move.now)) to.put(move.now, new LinkedHashSet<String>());
            to.get(move.now).add(move.entity);
        }
        for (Map.Entry<String, Map<String, Set<String>>> from : users.entrySet()) {
            String to = from.getValue().keySet().iterator().next();
            if (from.getValue().size() != 1 || to.equals(from.getKey())) continue;
            if (!out.renames.containsKey(to)) out.renames.put(to, from.getKey());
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
                if (to.getKey().equals(from.getKey())
                        || from.getKey().equals(out.renames.get(to.getKey()))
                        || to.getKey().equals(out.left.get(from.getKey()))) continue;
                for (String entity : to.getValue()) {
                    if (!out.copies.containsKey(entity)) out.copies.put(entity, new LinkedHashMap<String, String>());
                    out.copies.get(entity).put(to.getKey(), from.getKey());
                }
            }
        }
        return out;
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
                for (Map.Entry<String, String> en : left.entrySet())
                    if (en.getValue().equals(from)) en.setValue(to);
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
