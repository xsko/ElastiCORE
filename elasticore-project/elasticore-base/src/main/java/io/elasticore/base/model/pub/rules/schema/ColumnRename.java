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
 * A column the generator calls otherwise now, in the tables of the entities that have its field: another table may lose
 * a column of the old name and get one of the new name in the same change, and they are two columns there.
 *
 * It is marked on the table (Table.renamed), and the state a migration leaves keeps the mark: a column named rank may be
 * the field rank's, as an earlier release kept it, or the field role's, as this one does, and the names alone do not say.
 */
public final class ColumnRename {

    private final String was;
    private final String now;
    private final Set<String> entities;

    public ColumnRename(String was, String now, Collection<String> entities) {
        this.was = was;
        this.now = now;
        this.entities = new LinkedHashSet<String>(entities);
    }

    /** Says on a table of the model that its column is the one called otherwise before. */
    public void mark(Table t) {
        if (entities.contains(entityOf(t)) && t.column(now) != null) t.renamed(now, was);
    }

    /**
     * The entity whose rows, or whose history or list of values, the table keeps (Table.source): domain.Entity,
     * package.Entity (audit) or package.Entity.field.
     */
    private static String entityOf(Table t) {
        int note = t.source.indexOf(' ');
        String path = note < 0 ? t.source : t.source.substring(0, note);
        int dot = path.lastIndexOf('.');
        String last = path.substring(dot + 1);
        if (dot < 0 || last.isEmpty() || !Character.isLowerCase(last.charAt(0))) return last;
        return path.substring(path.lastIndexOf('.', dot - 1) + 1, dot);
    }

    /**
     * The renames a table of the state still needs to be the model's: {name, name before}. Not one the state has the
     * mark of - it was made, or the field had its name from the start - nor one of a column the state marks as another
     * field's. A column of the key is left to change by hand.
     */
    static Map<String, String> due(Table state, Table model) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> en : model.renamed().entrySet()) {
            String before = en.getValue();
            if (state.renamed().containsValue(before) || state.renamed().containsKey(before)) continue;
            if (state.column(before) != null && !state.primaryKey().contains(before)) out.put(en.getKey(), before);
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
