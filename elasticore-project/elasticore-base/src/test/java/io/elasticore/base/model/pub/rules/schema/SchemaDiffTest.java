package io.elasticore.base.model.pub.rules.schema;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a change of one column becomes: run at once when it only widens, waiting for review when it can lose data. */
public class SchemaDiffTest {

    private static Schema of(Column... columns) {
        Table t = new Table("item", "Shop.Item").of("Item");
        t.column(Column.of("item_id", ColumnType.BIGINT).nullable(false));
        for (Column c : columns) t.column(c);
        t.primaryKey("item_id");
        Schema s = new Schema();
        s.table(t);
        return s;
    }

    /** The model's tables marked with the columns called otherwise, as a run marks them. */
    private static List<SchemaDiff.Change> between(Schema before, Schema after, List<ColumnRename> renamed) {
        return SchemaDiff.between(before, marked(after, renamed));
    }

    private static Table.ForeignKey key(String... columns) {
        List<String> own = new java.util.ArrayList<String>();
        for (String c : columns) own.add("own_" + c);
        return new Table.ForeignKey("fk_item_own", own, "clerk", java.util.Arrays.asList(columns));
    }

    private static Schema clerks(Table.ForeignKey key, Table.Index unique) {
        Schema s = of(Column.of("own_area", ColumnType.TEXT).length(10), Column.of("own_no", ColumnType.BIGINT));
        Table clerk = new Table("clerk", "Clerk");
        clerk.column(Column.of("area", ColumnType.TEXT).length(10).nullable(false));
        clerk.column(Column.of("no", ColumnType.BIGINT).nullable(false));
        clerk.primaryKey(java.util.Arrays.asList("area", "no"));
        if (unique != null) clerk.index(unique);
        s.table(clerk);
        s.table("item").foreignKey(key);
        return s;
    }

    /** The states of 3.0 have a key on a part of a key, which no database has made: it is not dropped. */
    @Test
    public void aForeignKeyNoDatabaseTakesIsNotDropped() {
        SchemaDiff.Change change = only(clerks(key("area"), null), clerks(key("area", "no"), null));
        assertTrue(
                change.description.contains("fk_item_own") && !change.description.contains("drop"), change.description);

        // One a unique index holds is there, and so is one on the whole key, in whatever order.
        Table.Index area = new Table.Index("uk_clerk_area", Collections.singletonList("area"), true);
        assertEquals(
                2,
                SchemaDiff.between(clerks(key("area"), area), clerks(key("area", "no"), area))
                        .size());
        assertEquals(
                2,
                SchemaDiff.between(clerks(key("no", "area"), null), clerks(key("area", "no"), null))
                        .size());
        Table.Index plain = new Table.Index("ix_clerk_area", Collections.singletonList("area"), false);
        assertEquals(
                1,
                SchemaDiff.between(clerks(key("area"), plain), clerks(key("area", "no"), plain))
                        .size());
    }

    private static SchemaDiff.Change only(Schema before, Schema after) {
        List<SchemaDiff.Change> changes = SchemaDiff.between(before, after);
        assertEquals(1, changes.size(), changes.toString());
        return changes.get(0);
    }

    private static ColumnRename rename(String was, String now) {
        return new ColumnRename("Item", was, was, now, Collections.singletonList("Item"));
    }

    /** The table that says it is the entity's, whatever its name and its source; an entity may be named in lower case. */
    @Test
    public void aColumnIsRenamedInTheTablesOfItsEntities() {
        for (String entity : new String[] {"Item", "item", "Other", null}) {
            boolean its = "Item".equals(entity) || "item".equals(entity);
            List<ColumnRename> renamed = Collections.singletonList(new ColumnRename(
                    its ? entity : "Item",
                    "grade",
                    "grade",
                    "grade_cd",
                    Collections.singletonList(its ? entity : "Item")));
            assertEquals(
                    its ? "item.grade is now called grade_cd" : "column item.grade_cd",
                    between(from(entity, "grade"), from(entity, "grade_cd"), renamed)
                            .get(0)
                            .description);
            // letterCase = 'upper': the migration's names, not the state's.
            assertEquals(
                    its ? "ITEM.GRADE is now called GRADE_CD" : "column ITEM.GRADE_CD",
                    SchemaDiff.between(
                                    from(entity, "grade").upperCase(),
                                    marked(from(entity, "grade_cd"), renamed).upperCase())
                            .get(0)
                            .description);
        }
    }

    private static Schema from(String entity, String column) {
        Table t = new Table("item", "io.acme.item").of(entity);
        t.column(Column.of("item_id", ColumnType.BIGINT).nullable(false));
        t.column(Column.of(column, ColumnType.TEXT).length(3));
        t.primaryKey("item_id");
        Schema s = new Schema();
        s.table(t);
        return s;
    }

    /** A code of another length is a change behind the rename; another kind of value may be a field's that is gone. */
    @Test
    public void aColumnThatDoesNotFitIsNotRenamed() {
        List<ColumnRename> renamed = Collections.singletonList(rename("role", "role_cd"));
        Column now = code("role_cd").nullable(true);
        List<SchemaDiff.Change> changes =
                between(of(Column.of("role", ColumnType.TEXT).length(2)), of(now), renamed);
        assertEquals(
                java.util.Arrays.asList(
                        "ALTER TABLE item RENAME COLUMN role TO role_cd",
                        "ALTER TABLE item ALTER COLUMN role_cd TYPE VARCHAR(3)"),
                sql(changes, Database.POSTGRESQL));
        changes = between(of(Column.of("role", ColumnType.TEXT).length(10)), of(now), renamed);
        assertEquals(2, changes.size(), changes.toString());
        assertEquals("item.role is now called role_cd", changes.get(0).description);
        assertTrue(changes.get(1).description.contains("narrows or changes the type"), changes.get(1).description);
        assertFalse(changes.get(1).safe);
        // A chain whose codes got longer: each behind its own.
        changes = between(
                of(
                        Column.of("role", ColumnType.TEXT).length(2),
                        Column.of("rank", ColumnType.TEXT).length(2)),
                of(code("rank").nullable(true), code("rank_cd").nullable(true)),
                java.util.Arrays.asList(rename("role", "rank"), rename("rank", "rank_cd")));
        assertEquals(
                java.util.Arrays.asList(
                        "ALTER TABLE item RENAME COLUMN rank TO rank_cd",
                        "ALTER TABLE item RENAME COLUMN role TO rank",
                        "ALTER TABLE item ALTER COLUMN rank TYPE VARCHAR(3)",
                        "ALTER TABLE item ALTER COLUMN rank_cd TYPE VARCHAR(3)"),
                sql(changes, Database.POSTGRESQL));
        // A field the last build did not have: the column was another's, whatever it held.
        changes = between(
                of(code("role").nullable(true)),
                of(now),
                Collections.singletonList(rename("role", "role_cd").fresh()));
        assertEquals("column item.role_cd", changes.get(0).description);
        assertEquals(
                "item.role is no longer in the model - drop it once its values are not needed",
                changes.get(1).description);
        for (Column gone : new Column[] {Column.of("role", ColumnType.INTEGER)}) {
            changes = between(of(gone), of(now), renamed);
            assertEquals(2, changes.size(), changes.toString());
            assertEquals("column item.role_cd", changes.get(0).description);
            assertEquals(
                    "item.role is no longer in the model - drop it once its values are not needed: those of role_cd were kept"
                            + " in it before 3.1, copy them first if they are",
                    changes.get(1).description);
            assertFalse(changes.get(1).safe);
        }
    }

    private static Schema payments(String... columns) {
        Schema s = of();
        Table t = s.table("item");
        t.column(Column.of("dtype", ColumnType.TEXT).length(31).nullable(false));
        for (String c : columns) t.column(code(c).nullable(true));
        t.rows("dtype", "Card", "'CARD'").rows("dtype", "Gold", "'GOLD'").rows("dtype", "Bank", "'BANK'");
        return s;
    }

    private static ColumnRename of(String entity, String was, String now) {
        return new ColumnRename(entity, was, was, now, java.util.Arrays.asList(entity, "Item"));
    }

    /** One table for several entities: a column others stay with is not renamed, and its values are copied. */
    @Test
    public void aColumnOthersStayWithIsCopied() {
        List<ColumnRename> one = java.util.Arrays.asList(
                of("Card", "kind", "kind_cd"), of("Gold", "kind", "kind_cd"), of("Bank", "kind", "kind"));
        List<SchemaDiff.Change> changes = between(payments("kind"), payments("kind", "kind_cd"), one);
        assertEquals(
                java.util.Arrays.asList(
                        "ALTER TABLE item ADD COLUMN kind_cd VARCHAR(3)",
                        "UPDATE item SET kind_cd = kind WHERE dtype IN ('CARD', 'GOLD')"),
                sql(changes, Database.POSTGRESQL));
        assertEquals(
                "EXEC('UPDATE item SET kind_cd = kind WHERE dtype IN (''CARD'', ''GOLD'')')",
                sql(changes, Database.SQLSERVER).get(1));
        assertEquals(
                "UPDATE ITEM SET KIND_CD = KIND WHERE DTYPE IN ('CARD', 'GOLD')",
                sql(
                                SchemaDiff.between(
                                        payments("kind").upperCase(),
                                        marked(payments("kind", "kind_cd"), one).upperCase()),
                                Database.ORACLE)
                        .get(1));
        // Made once: the state says it, also when read again. The one that stayed goes later as any other field does.
        Schema made = Schema.fromJson(marked(payments("kind", "kind_cd"), one).toJson());
        assertTrue(between(made, payments("kind", "kind_cd"), one).isEmpty());
        changes = between(
                made,
                payments("kind_cd", "bank_kind"),
                java.util.Arrays.asList(of("Card", "kind", "kind_cd"), of("Bank", "kind", "bank_kind")));
        assertEquals("column item.bank_kind", changes.get(0).description);
        assertFalse(changes.get(1).safe, changes.get(1).description);

        // The other child's is a text of another length: the values of these rows fit.
        Schema wide = of(
                Column.of("dtype", ColumnType.TEXT).length(31).nullable(false),
                Column.of("kind", ColumnType.TEXT).length(10));
        Schema both = of(
                Column.of("dtype", ColumnType.TEXT).length(31).nullable(false),
                Column.of("kind", ColumnType.TEXT).length(10),
                code("kind_cd").nullable(true));
        both.table("item").rows("dtype", "Card", "'CARD'").rows("dtype", "Bank", "'BANK'");
        assertEquals(
                "UPDATE item SET kind_cd = kind WHERE dtype IN ('CARD')",
                sql(
                                between(
                                        wide,
                                        both,
                                        java.util.Arrays.asList(
                                                of("Card", "kind", "kind_cd"), of("Bank", "kind", "kind"))),
                                Database.H2)
                        .get(1));

        // Both leave it, each for a name of its own: two copies, and the old one waits.
        changes = between(
                payments("kind"),
                payments("kind_cd", "bank_kind"),
                java.util.Arrays.asList(of("Card", "kind", "kind_cd"), of("Bank", "kind", "bank_kind")));
        List<String> run = new java.util.ArrayList<String>();
        for (SchemaDiff.Change c : changes) if (c.safe) run.addAll(c.sql(Database.H2));
        assertEquals(
                java.util.Arrays.asList(
                        "ALTER TABLE item ADD COLUMN kind_cd VARCHAR(3)",
                        "ALTER TABLE item ADD COLUMN bank_kind VARCHAR(3)",
                        "UPDATE item SET kind_cd = kind WHERE dtype IN ('CARD')",
                        "UPDATE item SET bank_kind = kind WHERE dtype IN ('BANK')"),
                run);
        assertTrue(changes.get(4).description.startsWith("item.kind is no longer in the model"), changes.toString());

        // Two change places in the rows of one, and stay in those of the other: one statement reads both first.
        changes = between(
                payments("role", "rank"),
                payments("role", "rank"),
                java.util.Arrays.asList(
                        of("Card", "role", "rank"),
                        of("Card", "rank", "role"),
                        of("Bank", "role", "role"),
                        of("Bank", "rank", "rank")));
        assertEquals(
                Collections.singletonList("UPDATE item SET rank = role, role = rank WHERE dtype IN ('CARD')"),
                sql(changes, Database.H2));

        // A chain whose end others stay with.
        changes = between(
                payments("role", "rank"),
                payments("rank", "rank_cd"),
                java.util.Arrays.asList(
                        of("Card", "role", "rank"), of("Card", "rank", "rank_cd"), of("Bank", "rank", "rank")));
        run.clear();
        for (SchemaDiff.Change c : changes) if (c.safe) run.addAll(c.sql(Database.H2));
        assertEquals(
                java.util.Arrays.asList(
                        "ALTER TABLE item ADD COLUMN rank_cd VARCHAR(3)",
                        "UPDATE item SET rank = role, rank_cd = rank WHERE dtype IN ('CARD')"),
                run);
    }

    /** A unique index over rows that are there says how to find the ones it fails on. */
    @Test
    public void aUniqueIndexSaysWhatToLookAtFirst() {
        Schema after = of(code("grade"));
        after.table("item").index(new Table.Index("uk_item_grade", Collections.singletonList("grade"), true));
        String sql = SchemaDiff.render(SchemaDiff.between(of(code("grade")), after), Database.H2, 0, "x");
        assertTrue(
                sql.contains("-- unique index uk_item_grade\n"
                        + "-- It fails where rows share a value. These are the ones to look at first:\n"
                        + "-- SELECT grade FROM item GROUP BY grade HAVING COUNT(grade) > 1;\n"
                        + "CREATE UNIQUE INDEX uk_item_grade ON item (grade);\n"),
                sql);
    }

    private static List<String> sql(List<SchemaDiff.Change> changes, Database db) {
        List<String> out = new java.util.ArrayList<String>();
        for (SchemaDiff.Change c : changes) {
            assertTrue(c.safe, c.description);
            out.addAll(c.sql(db));
        }
        return out;
    }

    private static Column code(String name) {
        return Column.of(name, ColumnType.TEXT).length(3).nullable(false);
    }

    /** A name that goes from one column to another: the end of a chain first, two that change places over a third name. */
    @Test
    public void aNameGoesFromOneColumnToAnother() {
        // role: Role @column(rank), rank: Role @column(rank_cd)
        List<ColumnRename> chain = java.util.Arrays.asList(rename("role", "rank"), rename("rank", "rank_cd"));
        Schema before = of(code("role"), code("rank"));
        List<SchemaDiff.Change> changes = between(before, of(code("rank"), code("rank_cd")), chain);
        assertEquals(
                java.util.Arrays.asList(
                        "ALTER TABLE item RENAME COLUMN rank TO rank_cd",
                        "ALTER TABLE item RENAME COLUMN role TO rank"),
                sql(changes, Database.POSTGRESQL));
        // The state is another's to read: the comparison leaves it as it was.
        assertTrue(before.table("item").column("role") != null);

        // role: Role @column(rank), rank: Role @column(role)
        List<ColumnRename> swap = java.util.Arrays.asList(rename("role", "rank"), rename("rank", "role"));
        changes = between(of(code("role"), code("rank")), of(code("rank"), code("role")), swap);
        assertEquals(
                java.util.Arrays.asList(
                        "ALTER TABLE item RENAME COLUMN rank TO rank_was",
                        "ALTER TABLE item RENAME COLUMN role TO rank",
                        "ALTER TABLE item RENAME COLUMN rank_was TO role"),
                sql(changes, Database.ORACLE));
        assertEquals(
                java.util.Arrays.asList(
                        "EXEC sp_rename 'item.rank', 'rank_was', 'COLUMN'",
                        "EXEC sp_rename 'item.role', 'rank', 'COLUMN'",
                        "EXEC sp_rename 'item.rank_was', 'role', 'COLUMN'"),
                sql(changes, Database.SQLSERVER));
        assertEquals(
                java.util.Arrays.asList(
                        "ALTER TABLE ITEM ALTER COLUMN RANK RENAME TO RANK_WAS",
                        "ALTER TABLE ITEM ALTER COLUMN ROLE RENAME TO RANK",
                        "ALTER TABLE ITEM ALTER COLUMN RANK_WAS RENAME TO ROLE"),
                sql(
                        SchemaDiff.between(
                                of(code("role"), code("rank")).upperCase(),
                                marked(of(code("rank"), code("role")), swap).upperCase()),
                        Database.H2));

        // The state the migration leaves has the same names: it says which reading they have, also when read again.
        Schema made =
                Schema.fromJson(marked(of(code("rank"), code("role")), swap).toJson());
        assertTrue(between(made, of(code("rank"), code("role")), swap).isEmpty());
        changes = between(made, of(code("rank"), code("role"), code("size").nullable(true)), swap);
        assertEquals(1, changes.size(), changes.toString());
        assertEquals("column item.size", changes.get(0).description);

        // Three round in a circle, and a column that is in the model no more and has the name.
        List<ColumnRename> three = java.util.Arrays.asList(rename("a", "b"), rename("b", "c"), rename("c", "a"));
        changes = between(of(code("a"), code("b"), code("c")), of(code("a"), code("b"), code("c")), three);
        assertEquals(4, sql(changes, Database.H2).size(), changes.toString());
        List<ColumnRename> one = Collections.singletonList(rename("role", "rank"));
        changes = between(of(code("role"), code("rank")), of(code("rank")), one);
        assertEquals("item.rank gives its name to another column: rank_was", changes.get(0).description);
        assertEquals("item.role is now called rank", changes.get(1).description);
        assertTrue(
                changes.get(2).description.startsWith("item.rank_was is no longer in the model"), changes.toString());
        assertFalse(changes.get(2).safe);

        // From then on a name is the DSL's to change, as any other field's: a new column, and the old one to review.
        made = Schema.fromJson(marked(of(code("rank"), code("rank_cd")), chain).toJson());
        for (SchemaDiff.Change c : between(
                made,
                of(code("rank"), code("rk")),
                java.util.Arrays.asList(rename("role", "rank"), rename("rank", "rk")))) {
            assertFalse(c.description.contains("now called"), c.description);
        }
        // The names taken back: the same columns, and nothing to run.
        assertTrue(SchemaDiff.between(made, of(code("rank"), code("rank_cd"))).isEmpty());
    }

    private static Schema marked(Schema s, List<ColumnRename> renamed) {
        for (ColumnRename r : renamed) for (Table t : s.tables()) r.mark(t);
        return s.enumColumnsAsMarked();
    }

    /** An index stays on its column: one of the same words that is on another now is made again. */
    @Test
    public void anIndexGoesWithItsColumn() {
        List<ColumnRename> swap = java.util.Arrays.asList(rename("role", "rank"), rename("rank", "role"));
        Schema before = of(code("role"), code("rank"));
        before.table("item").index(new Table.Index("ix_role", Collections.singletonList("role"), false));
        // The model's index is on the column called role now, which is the other field's.
        Schema after = of(code("rank"), code("role"));
        after.table("item").index(new Table.Index("ix_role", Collections.singletonList("role"), false));
        List<String> sql = sql(between(before, after, swap), Database.POSTGRESQL);
        assertEquals("DROP INDEX ix_role", sql.get(3));
        assertEquals("CREATE INDEX ix_role ON item (role)", sql.get(4));
        // And one on the column that was renamed needs nothing.
        after = of(code("rank"), code("role"));
        after.table("item").index(new Table.Index("ix_role", Collections.singletonList("rank"), false));
        assertEquals(3, sql(between(before, after, swap), Database.POSTGRESQL).size());
    }

    /** The column keeps its values, and what else changes of it is a change of its own. */
    @Test
    public void aColumnCalledOtherwiseIsRenamed() {
        List<ColumnRename> renamed = Collections.singletonList(rename("grade", "grade_cd"));
        Column was =
                Column.of("grade", ColumnType.TEXT).length(3).nullable(false).ascii(true);
        Column now = was.named("grade_cd").nullable(false);
        List<SchemaDiff.Change> changes = between(of(was), of(now), renamed);
        assertEquals(1, changes.size(), changes.toString());
        assertTrue(changes.get(0).safe);
        assertEquals("item.grade is now called grade_cd", changes.get(0).description);
        assertEquals(
                Collections.singletonList("ALTER TABLE item ALTER COLUMN grade RENAME TO grade_cd"),
                changes.get(0).sql(Database.H2));
        assertEquals(
                Collections.singletonList("EXEC sp_rename 'item.grade', 'grade_cd', 'COLUMN'"),
                changes.get(0).sql(Database.SQLSERVER));
        for (Database db : new Database[] {Database.ORACLE, Database.POSTGRESQL}) {
            assertEquals(
                    Collections.singletonList("ALTER TABLE item RENAME COLUMN grade TO grade_cd"),
                    changes.get(0).sql(db));
        }

        // Optional too: a change of its own, by the new name.
        changes = between(of(was), of(now.nullable(true)), renamed);
        assertEquals(2, changes.size(), changes.toString());
        assertEquals("item.grade_cd may now be empty", changes.get(1).description);

        // The old name another field has now: the column is the enumeration's all the same, and the other field's is
        // new.
        changes = between(of(was), of(was, now), renamed);
        assertEquals("item.grade is now called grade_cd", changes.get(0).description);
        assertTrue(changes.get(1).description.startsWith("column item.grade"), changes.toString());
        // One the state has by its name; a table without it.
        assertTrue(between(of(now), of(now), renamed).isEmpty());
        assertEquals("column item.grade_cd", between(of(), of(now), renamed).get(0).description);

        // A column of the key is changed by hand, as before.
        Schema keyed = of(was);
        keyed.table("item").primaryKey("grade");
        Schema after = of(now);
        after.table("item").primaryKey("grade_cd");
        for (SchemaDiff.Change c : between(keyed, after, renamed)) {
            assertFalse(c.description.contains("now called"), c.description);
        }
    }

    @Test
    public void whatANameTakenOverChangesIsSaidAndWaitsWhereItMatters() {
        // An index and a key the state took over; the column they are on changes.
        Schema before = of(Column.of("code", ColumnType.TEXT).length(10), Column.of("owner_id", ColumnType.BIGINT));
        before.table("item").index(new Table.Index("ix_item_code", Collections.singletonList("code"), false));
        before.table("item")
                .foreignKey(new Table.ForeignKey(
                        "fk_item_owner",
                        Collections.singletonList("owner_id"),
                        "owner",
                        Collections.singletonList("owner_id")));
        before.takeOverKeysAndIndexes();
        before.databases().add(Database.SQLSERVER.id);

        // Dropped by a name taken over: waits everywhere, and says why.
        Schema without = of(Column.of("code", ColumnType.TEXT).length(10), Column.of("owner_id", ColumnType.BIGINT));
        for (SchemaDiff.Change c : SchemaDiff.between(before, without)) {
            assertFalse(c.safe, c.description);
            assertTrue(c.description.contains("-PddlBaseline"), c.description);
        }
        // The same drops of names not taken over: as written, and nothing said of a baseline.
        Schema plain = of(Column.of("code", ColumnType.TEXT).length(10), Column.of("owner_id", ColumnType.BIGINT));
        plain.table("item").index(new Table.Index("ix_item_code", Collections.singletonList("code"), false));
        plain.table("item")
                .foreignKey(new Table.ForeignKey(
                        "fk_item_owner",
                        Collections.singletonList("owner_id"),
                        "owner",
                        Collections.singletonList("owner_id")));
        for (SchemaDiff.Change c : SchemaDiff.between(plain, without)) {
            assertTrue(c.safe, c.description);
            assertFalse(c.description.contains("-PddlBaseline"), c.description);
        }
        // Made again by such a name, with other columns: the drop and the making both wait, and say so.
        Schema moved = of(Column.of("code", ColumnType.TEXT).length(10), Column.of("owner_id", ColumnType.BIGINT));
        moved.table("item").index(new Table.Index("ix_item_code", java.util.Arrays.asList("code", "owner_id"), false));
        moved.table("item")
                .foreignKey(new Table.ForeignKey(
                        "fk_item_owner",
                        java.util.Arrays.asList("owner_id", "code"),
                        "owner",
                        java.util.Arrays.asList("owner_id", "code")));
        List<SchemaDiff.Change> again = SchemaDiff.between(before, moved);
        assertEquals(4, again.size(), again.toString());
        for (SchemaDiff.Change c : again) {
            assertFalse(c.safe, c.description);
            assertTrue(c.description.contains("-PddlBaseline"), c.description);
        }
        for (SchemaDiff.Change c : SchemaDiff.between(plain, moved)) {
            assertTrue(c.safe, c.description);
            assertFalse(c.description.contains("-PddlBaseline"), c.description);
        }

        // The key's column may now be empty... it was already; made required, around a key taken over:
        // a review everywhere (rows may be empty), named; may be empty again: SQL Server alone waits.
        Schema required = of(
                Column.of("code", ColumnType.TEXT).length(10),
                Column.of("owner_id", ColumnType.BIGINT).nullable(false));
        required.table("item").index(new Table.Index("ix_item_code", Collections.singletonList("code"), false));
        required.table("item")
                .foreignKey(new Table.ForeignKey(
                        "fk_item_owner",
                        Collections.singletonList("owner_id"),
                        "owner",
                        Collections.singletonList("owner_id")));
        SchemaDiff.Change closing = only(before, required);
        assertFalse(closing.safe, closing.description);
        assertTrue(
                closing.description.contains("is now required") && closing.description.contains("fk_item_owner"),
                closing.description);
        required.takeOverKeysAndIndexes();
        required.databases().add(Database.SQLSERVER.id);
        Schema opened = of(Column.of("code", ColumnType.TEXT).length(10), Column.of("owner_id", ColumnType.BIGINT));
        opened.table("item").index(new Table.Index("ix_item_code", Collections.singletonList("code"), false));
        opened.table("item")
                .foreignKey(new Table.ForeignKey(
                        "fk_item_owner",
                        Collections.singletonList("owner_id"),
                        "owner",
                        Collections.singletonList("owner_id")));
        SchemaDiff.Change opening = only(required, opened);
        assertTrue(
                opening.description.contains("may now be empty") && opening.description.contains("fk_item_owner"),
                opening.description);
        assertTrue(opening.safeOn(Database.POSTGRESQL), opening.description);
        assertFalse(opening.safeOn(Database.SQLSERVER), opening.description);
        // With no name taken over, SQL Server's history runs it too.
        SchemaDiff.Change free = only(plain, required);
        assertFalse(free.description.contains("-PddlBaseline"), free.description);
        Schema plainRequired = of(
                Column.of("code", ColumnType.TEXT).length(10),
                Column.of("owner_id", ColumnType.BIGINT).nullable(false));
        plainRequired.databases().add(Database.SQLSERVER.id);
        Schema plainOpened =
                of(Column.of("code", ColumnType.TEXT).length(10), Column.of("owner_id", ColumnType.BIGINT));
        assertTrue(only(plainRequired, plainOpened).safeOn(Database.SQLSERVER));
    }

    @Test
    public void aNameTakenOverWaitsOnlyOnTheDatabasesItWasTakenOverFrom() {
        // Taken over from H2's history; PostgreSQL and SQL Server came after, by the model's names.
        Schema before = of(Column.of("code", ColumnType.TEXT).length(10));
        before.table("item").index(new Table.Index("ix_item_code", Collections.singletonList("code"), false));
        before.takeOverKeysAndIndexes(Collections.singletonList(Database.H2.id));
        before.databases().add(Database.H2.id);
        before.databases().add(Database.POSTGRESQL.id);
        before.databases().add(Database.SQLSERVER.id);
        Schema read = Schema.fromJson(before.toJson());
        assertEquals(before.takenOverOn(), read.takenOverOn());

        // The index made again with another column: dropped and made by the name - waits on H2 alone.
        Schema moved = of(Column.of("code", ColumnType.TEXT).length(10));
        moved.table("item").index(new Table.Index("ix_item_code", java.util.Arrays.asList("code", "item_id"), false));
        List<SchemaDiff.Change> changes = SchemaDiff.between(read, moved);
        assertEquals(2, changes.size(), changes.toString());
        for (SchemaDiff.Change c : changes) {
            // Said in every database's file: where it holds.
            assertTrue(c.description.contains(" - on h2, its name was taken over with -PddlBaseline"), c.description);
            assertFalse(c.safeOn(Database.H2), c.description);
            assertTrue(c.safeOn(Database.POSTGRESQL) && c.safeOn(Database.SQLSERVER), c.description);
        }
        // Widening the column: SQL Server's drop-and-make-again is by its own name there - nothing waits.
        Schema wider = of(Column.of("code", ColumnType.TEXT).length(20));
        wider.table("item").index(new Table.Index("ix_item_code", Collections.singletonList("code"), false));
        SchemaDiff.Change widened = only(read, wider);
        assertTrue(widened.safeOn(Database.SQLSERVER), widened.description);
        assertFalse(widened.description.contains("-PddlBaseline"), widened.description);

        // A name kept by the next state stays taken over from H2 alone.
        Schema next = of(Column.of("code", ColumnType.TEXT).length(10));
        next.table("item").index(new Table.Index("ix_item_code", Collections.singletonList("code"), false));
        next.keepTakenOver(read);
        assertEquals(Collections.singleton(Database.H2.id), next.takenOverOn());
        Schema gone = of(Column.of("code", ColumnType.TEXT).length(10));
        gone.keepTakenOver(read);
        assertTrue(gone.takenOverOn().isEmpty() && !gone.toJson().contains("takenOver"), gone.toJson());
    }

    @Test
    public void aColumnChangeSaysWhatItIs() {
        SchemaDiff.Change narrows = only(
                of(Column.of("name", ColumnType.TEXT).length(40)),
                of(Column.of("name", ColumnType.TEXT).length(20)));
        assertFalse(narrows.safe);
        assertTrue(narrows.description.contains("narrows or changes the type"), narrows.description);
        SchemaDiff.Change widens = only(
                of(Column.of("name", ColumnType.TEXT).length(20)),
                of(Column.of("name", ColumnType.TEXT).length(40)));
        assertTrue(widens.safe);
        assertFalse(widens.description.contains(" - "), widens.description);
        // A column of the key: by hand, whether it widens or not.
        Table wider = new Table("item", "Item");
        wider.column(Column.of("item_id", ColumnType.DECIMAL).decimal(20, 0).nullable(false));
        wider.primaryKey("item_id");
        Schema keyAfter = new Schema();
        keyAfter.table(wider);
        SchemaDiff.Change key = only(of(), keyAfter);
        assertFalse(key.safe);
        assertTrue(key.description.contains("a column of the key"), key.description);
    }

    @Test
    public void aLongerTextOrMoreDigitsRunAtOnce() {
        assertTrue(only(of(Column.of("name", ColumnType.TEXT).length(40)),
                of(Column.of("name", ColumnType.TEXT).length(80))).safe);
        assertTrue(only(of(Column.of("price", ColumnType.DECIMAL).decimal(10, 2)),
                of(Column.of("price", ColumnType.DECIMAL).decimal(14, 2))).safe);
    }

    @Test
    public void aDecimalThatSaidNoneNarrowsWhenItSaysLess() {
        // No precision is DECIMAL(38,2): a declared (12,2) is narrower.
        SchemaDiff.Change c = only(of(Column.of("price", ColumnType.DECIMAL)),
                of(Column.of("price", ColumnType.DECIMAL).decimal(12, 2)));
        assertFalse(c.safe, c.description);
        // And fewer digits after the point, with as many in all, is narrower too.
        assertFalse(only(of(Column.of("rate", ColumnType.DECIMAL).decimal(12, 4)),
                of(Column.of("rate", ColumnType.DECIMAL).decimal(12, 2))).safe);
    }

    @Test
    public void aTextGrowingPastOraclesInlineLimitIsATypeChange() {
        // VARCHAR2(4000 CHAR) -> CLOB: no ALTER makes one of the other.
        SchemaDiff.Change c = only(of(Column.of("memo", ColumnType.TEXT).length(2000)),
                of(Column.of("memo", ColumnType.TEXT).length(8000)));
        assertFalse(c.safe, c.description);
    }

    @Test
    public void sqlServerKeepsTheColumnsNullabilityAndItsIndexes() {
        Schema before = of(Column.of("code", ColumnType.TEXT).length(10).nullable(false));
        before.table("item").index(new Table.Index("uk_item_code", Collections.singletonList("code"), true));
        Schema after = of(Column.of("code", ColumnType.TEXT).length(20).nullable(false));
        after.table("item").index(new Table.Index("uk_item_code", Collections.singletonList("code"), true));
        SchemaDiff.Change c = only(before, after);
        assertTrue(c.safe, c.description);
        List<String> sql = c.sql(Database.SQLSERVER);
        assertEquals("DROP INDEX uk_item_code ON item", sql.get(0));
        assertEquals("ALTER TABLE item ALTER COLUMN code NVARCHAR(20) NOT NULL", sql.get(1));
        assertTrue(sql.get(2).startsWith("CREATE UNIQUE INDEX uk_item_code ON item (code)"), sql.get(2));
        // A column that becomes required: its type change keeps it nullable; the NOT NULL waits for review.
        List<SchemaDiff.Change> both = SchemaDiff.between(of(Column.of("note", ColumnType.TEXT).length(10)),
                of(Column.of("note", ColumnType.TEXT).length(20).nullable(false)));
        assertEquals(2, both.size(), both.toString());
        assertEquals("ALTER TABLE item ALTER COLUMN note NVARCHAR(20) NULL", both.get(0).sql(Database.SQLSERVER).get(0));
        assertTrue(both.get(0).safe);
        assertFalse(both.get(1).safe);
    }

    @Test
    public void anIndexByANameTakenOverIsNotDroppedAndMadeAgainAsWritten() {
        // A history of the project's own made the index, and the state took its name over (-PddlBaseline):
        // the database may hold it by another name, or as a constraint.
        Schema before = of(Column.of("code", ColumnType.TEXT).length(10).nullable(false));
        before.table("item").index(new Table.Index("uk_item_code", Collections.singletonList("code"), true));
        before.takeOverKeysAndIndexes();
        Schema after = of(Column.of("code", ColumnType.TEXT).length(20).nullable(false));
        after.table("item").index(new Table.Index("uk_item_code", Collections.singletonList("code"), true));

        // Widening the column runs at once where no history is for SQL Server - no index is touched there.
        assertTrue(only(before, after).safe, only(before, after).description);
        // On SQL Server the widening drops the index and makes it again: it waits there, and only there -
        // PostgreSQL in the same history widens the column at once.
        before.databases().add(Database.POSTGRESQL.id);
        before.databases().add(Database.SQLSERVER.id);
        SchemaDiff.Change around = only(before, after);
        assertFalse(around.safeOn(Database.SQLSERVER));
        assertTrue(around.safeOn(Database.POSTGRESQL));
        assertTrue(
                around.description.contains("uk_item_code") && around.description.contains("-PddlBaseline"),
                around.description);
        List<SchemaDiff.Change> one = Collections.singletonList(around);
        assertTrue(
                SchemaDiff.render(one, Database.SQLSERVER, 0, "t").contains("-- ALTER TABLE"),
                SchemaDiff.render(one, Database.SQLSERVER, 0, "t"));
        assertTrue(
                SchemaDiff.render(one, Database.POSTGRESQL, 0, "t").contains("\nALTER TABLE"),
                SchemaDiff.render(one, Database.POSTGRESQL, 0, "t"));

        // The index itself changes: dropped and made again by that name, both wait.
        Schema moved = of(Column.of("code", ColumnType.TEXT).length(10).nullable(false));
        moved.table("item").index(new Table.Index("uk_item_code", java.util.Arrays.asList("code", "item_id"), true));
        List<SchemaDiff.Change> changes = SchemaDiff.between(before, moved);
        assertEquals(2, changes.size(), changes.toString());
        for (SchemaDiff.Change c : changes) assertFalse(c.safe, c.description);
        // Without a name taken over, the same change runs as written.
        Schema plain = of(Column.of("code", ColumnType.TEXT).length(10).nullable(false));
        plain.table("item").index(new Table.Index("uk_item_code", Collections.singletonList("code"), true));
        for (SchemaDiff.Change c : SchemaDiff.between(plain, moved)) assertTrue(c.safe, c.description);
    }

    private static Schema coverage(String table) {
        return coverage(table, true);
    }

    private static Schema coverage(String table, boolean indexed) {
        Table t = new Table(table, "Coverage");
        t.column(Column.of("coverage_id", ColumnType.BIGINT).nullable(false));
        t.column(Column.of("coverage_code", ColumnType.TEXT).length(30).nullable(false));
        t.primaryKey("coverage_id");
        if (indexed)
            t.index(new Table.Index("uk_coverage_product_code", Collections.singletonList("coverage_code"), true));
        Schema s = new Schema();
        s.table(t);
        return s;
    }

    /**
     * Issue 329: the table renamed (a table.prefix added), the old one kept for its rows. The new table's index takes
     * the old one's name, which PostgreSQL, Oracle and H2 hold once in a schema: the old index goes first, and the
     * old table still waits for review.
     */
    @Test
    public void anIndexNameAnotherTableTakesIsDroppedFirst() {
        Schema before = coverage("coverage");
        Schema after = coverage("jp_coverage");
        List<SchemaDiff.Change> changes = SchemaDiff.between(before, after);
        String pg = SchemaDiff.render(changes, Database.POSTGRESQL, 19, "rename");
        int drop = pg.indexOf("DROP INDEX uk_coverage_product_code");
        int create = pg.indexOf("CREATE UNIQUE INDEX uk_coverage_product_code ON jp_coverage");
        assertTrue(drop >= 0 && create > drop, pg);
        // Run as written: it drops an index, not rows - the old table's drop still waits.
        assertTrue(pg.indexOf("-- DROP TABLE coverage") > create, pg);
        int drops = 0;
        for (SchemaDiff.Change c : changes) {
            if (!c.description.startsWith("drop index")) continue;
            drops++;
            assertTrue(c.safe, c.description);
            assertEquals("drop index uk_coverage_product_code of coverage - jp_coverage takes its name", c.description);
        }
        assertEquals(1, drops, changes.toString());
        assertTrue(SchemaDiff.render(changes, Database.SQLSERVER, 19, "rename")
                .contains("DROP INDEX uk_coverage_product_code ON coverage"));
    }

    /** An index moved from one kept table to another: dropped once, before it is made on the other. */
    @Test
    public void anIndexMovedBetweenTablesIsDroppedOnce() {
        Schema before = coverage("coverage");
        Table other = new Table("coverage_line", "CoverageLine");
        other.column(Column.of("line_id", ColumnType.BIGINT).nullable(false));
        other.column(Column.of("coverage_code", ColumnType.TEXT).length(30).nullable(false));
        other.primaryKey("line_id");
        before.table(other);
        Schema after = coverage("coverage", false);
        Table moved = new Table("coverage_line", "CoverageLine");
        moved.column(Column.of("line_id", ColumnType.BIGINT).nullable(false));
        moved.column(Column.of("coverage_code", ColumnType.TEXT).length(30).nullable(false));
        moved.primaryKey("line_id");
        moved.index(new Table.Index("UK_COVERAGE_PRODUCT_CODE", Collections.singletonList("coverage_code"), true));
        after.table(moved);
        String pg = SchemaDiff.render(SchemaDiff.between(before, after), Database.POSTGRESQL, 19, "move");
        int drop = pg.indexOf("DROP INDEX uk_coverage_product_code");
        assertTrue(drop >= 0 && pg.indexOf("CREATE UNIQUE INDEX UK_COVERAGE_PRODUCT_CODE ON coverage_line") > drop, pg);
        assertEquals(drop, pg.lastIndexOf("DROP INDEX"), pg);
    }

    /** A name the old table keeps in the model is not taken: nothing is dropped. */
    @Test
    public void aNameStillHeldIsNotDropped() {
        Schema before = coverage("coverage");
        Schema after = coverage("coverage");
        Table copy = new Table("jp_coverage", "Coverage");
        copy.column(Column.of("coverage_id", ColumnType.BIGINT).nullable(false));
        copy.primaryKey("coverage_id");
        copy.index(new Table.Index("uk_coverage_product_code", Collections.singletonList("coverage_id"), true));
        after.table(copy);
        for (SchemaDiff.Change c : SchemaDiff.between(before, after)) {
            assertFalse(c.description.startsWith("drop index"), c.description);
        }
    }

    /** An index a rule asks for, and not the model: a table with rows gets it when somebody has looked at them. */
    @Test
    public void anIndexARuleAsksForWaitsForReviewWhereThereAreRows() {
        Schema before = of(Column.of("login", ColumnType.TEXT).length(20));
        Schema after = of(Column.of("login", ColumnType.TEXT).length(20));
        after.table("item").index(new Table.Index("uk_item_login", Collections.singletonList("login"), true));
        SchemaDiff.Change runs = only(before, after);
        assertTrue(runs.safe, runs.description);

        after.table("item").uniqueToReview("LOGIN");
        SchemaDiff.Change waits = only(before, after);
        assertTrue(!waits.safe && waits.description.contains("uk_item_login"), waits.description);
        String sql = SchemaDiff.render(Collections.singletonList(waits), Database.H2, 0, "Changes");
        assertTrue(sql.contains("\n-- SELECT login FROM item GROUP BY login HAVING COUNT(login) > 1;\n"), sql);
        assertTrue(sql.contains("\n-- CREATE UNIQUE INDEX uk_item_login ON item (login);"), sql);
        assertTrue(!sql.contains("\nCREATE"), sql);

        // A new table has it from the start.
        for (SchemaDiff.Change c : SchemaDiff.between(new Schema(), after)) assertTrue(c.safe, c.description);
    }

    private static Schema loans(ColumnType type, int held, int key) {
        Schema s = new Schema();
        Table card = new Table("card", "Shop.Card");
        card.column(Column.of("card_no", ColumnType.TEXT).length(key).nullable(false));
        card.primaryKey("card_no");
        s.table(card);
        Table loan = new Table("loan", "Shop.Loan");
        loan.column(Column.of("loan_id", ColumnType.BIGINT).nullable(false));
        loan.column(Column.of("noted", type).length(held));
        loan.primaryKey("loan_id");
        loan.foreignKey(new Table.ForeignKey(
                "fk_loan_card", Collections.singletonList("noted"), "card", Collections.singletonList("card_no")));
        s.table(loan);
        return s;
    }

    private static String migration(Schema before, Schema after, Database db) {
        List<SchemaDiff.Change> changes = SchemaDiff.on(SchemaDiff.between(before, after), db);
        return changes.isEmpty() ? "" : SchemaDiff.render(changes, db, 0, "x");
    }

    private static final String ADD =
            "ALTER TABLE loan ADD CONSTRAINT fk_loan_card FOREIGN KEY (noted) REFERENCES card (card_no);";
    private static final String DROP = "ALTER TABLE loan DROP CONSTRAINT fk_loan_card;";
    private static final String WIDER = "ALTER TABLE loan ALTER COLUMN noted NVARCHAR(20) NULL;";

    /** SQL Server has a foreign key only between columns of one type and length, the others between those of one kind. */
    @Test
    public void aForeignKeyIsWrittenOnlyForADatabaseThatTakesIt() {
        Schema none = new Schema();
        Schema other = loans(ColumnType.TEXT, 20, 12);
        assertFalse(migration(none, other, Database.SQLSERVER).contains("fk_loan_card"));
        Schema number = loans(ColumnType.BIGINT, 0, 12);
        for (Database db : Database.values()) {
            assertTrue(migration(none, loans(ColumnType.TEXT, 12, 12), db).contains("\n" + ADD), db.id);
            assertEquals(db != Database.SQLSERVER, migration(none, other, db).contains("\n" + ADD), db.id);
            assertEquals(db == Database.H2, migration(none, number, db).contains("\n" + ADD), db.id);
        }
        Column whole = Column.of("a", ColumnType.INTEGER), big = Column.of("b", ColumnType.BIGINT);
        assertTrue(Database.POSTGRESQL.takes(whole, big, 0));
        assertTrue(Database.ORACLE.takes(whole, big, 0));
        assertFalse(Database.SQLSERVER.takes(whole, big, 0));
        assertTrue(Database.POSTGRESQL.takes(Column.of("a", ColumnType.LONG_TEXT), Column.of("b", ColumnType.TEXT), 0));
        assertFalse(Database.POSTGRESQL.takes(Column.of("a", ColumnType.UUID), Column.of("b", ColumnType.TEXT), 0));
    }

    /** The column gets longer than the key: the foreign key goes before it, and is not made again. */
    @Test
    public void aForeignKeySqlServerTakesNoMoreIsDropped() {
        Schema before = loans(ColumnType.TEXT, 12, 12), after = loans(ColumnType.TEXT, 20, 12);
        String sql = migration(before, after, Database.SQLSERVER);
        assertTrue(sql.contains("\n" + DROP), sql);
        assertTrue(sql.indexOf(DROP) < sql.indexOf("\n" + WIDER), sql);
        assertFalse(sql.contains(ADD), sql);
        assertFalse(migration(before, after, Database.POSTGRESQL).contains("fk_loan_card"));

        // It gets shorter: what narrows waits, and the foreign key with it.
        String narrower = migration(before, loans(ColumnType.TEXT, 8, 12), Database.SQLSERVER);
        assertTrue(narrower.contains("\n-- " + DROP), narrower);
        assertFalse(narrower.contains("\n" + DROP), narrower);

        // Out of the model, it is dropped where it was made.
        Schema gone = loans(ColumnType.TEXT, 20, 12);
        Schema without = new Schema();
        without.table(gone.table("card"));
        Table loan = new Table("loan", "Shop.Loan");
        for (Column c : gone.table("loan").columns()) loan.column(c);
        loan.primaryKey("loan_id");
        without.table(loan);
        assertEquals("", migration(gone, without, Database.SQLSERVER));
        assertTrue(migration(gone, without, Database.ORACLE).contains("\n" + DROP));
    }

    /** The column gets the length of the key: the rows were never checked, so the foreign key waits. */
    @Test
    public void aForeignKeySqlServerTakesNowWaitsForReview() {
        Schema before = loans(ColumnType.TEXT, 12, 20), after = loans(ColumnType.TEXT, 20, 20);
        String sql = migration(before, after, Database.SQLSERVER);
        assertTrue(sql.contains("\n" + WIDER), sql);
        assertFalse(sql.contains(DROP), sql);
        assertTrue(sql.contains("rows that point at nothing make it fail: look first\n-- " + ADD), sql);
        assertFalse(migration(before, after, Database.H2).contains("fk_loan_card"));
    }

    /** The key gets longer, by hand, and what refers to it with it: SQL Server makes no foreign key in between. */
    @Test
    public void aLongerKeyTakesItsReferencesAlongOnSqlServer() {
        Schema before = loans(ColumnType.TEXT, 12, 12), after = loans(ColumnType.TEXT, 20, 20);
        String sql = migration(before, after, Database.SQLSERVER);
        assertTrue(sql.contains("\n-- " + DROP + "\n-- " + WIDER + "\n-- " + ADD), sql);
        assertFalse(sql.contains("\n" + WIDER), sql);
        assertTrue(migration(before, after, Database.POSTGRESQL)
                .contains("\nALTER TABLE loan ALTER COLUMN noted TYPE VARCHAR(20);"));
    }
}
