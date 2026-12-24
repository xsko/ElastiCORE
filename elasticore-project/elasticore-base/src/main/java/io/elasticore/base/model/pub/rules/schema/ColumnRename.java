package io.elasticore.base.model.pub.rules.schema;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A column the generator calls otherwise now, in the tables of the entities that have its field: another table may lose
 * a column of the old name and get one of the new name in the same change, and they are two columns there.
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

    /** What the table called the column until now, as the table writes it; null where this is not its rename. */
    String formerOf(Column column, Table before, Table after) {
        if (!now.equalsIgnoreCase(column.name) || !entities.contains(entityOf(after))) return null;
        // The names are upper case with letterCase = 'upper'.
        for (Column c : before.columns()) if (c.name.equalsIgnoreCase(was)) return c.name;
        return null;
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
}
