package io.elasticore.base.model.pub.rules;

import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.Entity;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The annotations of JPA and Hibernate the DSL hands to an entity's class as written ({@code @jpa:Where(...)}, the
 * {@code @entity:} mappings of env.yml), and which of the generated classes has each. What JPA and Hibernate read off
 * an {@code @Entity} alone does nothing on a mapped superclass, without a word: it is on the class with the table, also
 * where an {@code @abstract} parent declares it. A row filter is on the superclass as well, where Hibernate 7 reads it:
 * none is ever taken off a class that had it. The entity rules, the build's warnings and the semantic model ask here, so
 * the code and what is said of it are the same.
 */
public final class ClassLines {

    /**
     * Read off the entity's own class. Asked of Hibernate 6.4, 6.6, 7.2 and 7.4, by the metadata it makes of a mapped
     * superclass with the annotation, of an entity with it and of neither: each of these does nothing on the superclass
     * in 6.x, or stops the start; in 7 {@code @SQLRestriction} alone holds there too. The others Hibernate reads off
     * both ({@code @Filter}, {@code @FilterDef}, {@code @FetchProfile}, {@code @SoftDelete}, the named queries,
     * {@code @SqlResultSetMapping}, {@code @AttributeOverride}, {@code @Convert}, {@code @EntityListeners}), and one it
     * does not know is not moved.
     */
    private static final Set<String> ENTITY_ONLY = names(
            "Entity Table Inheritance DiscriminatorColumn DiscriminatorValue DiscriminatorFormula DiscriminatorOptions"
                    + " SecondaryTable SecondaryTables PrimaryKeyJoinColumn PrimaryKeyJoinColumns Cacheable"
                    + " NamedEntityGraph NamedEntityGraphs Where SQLRestriction SQLDelete SQLInsert SQLUpdate SQLSelect"
                    + " Loader Subselect View Synchronize RowId Check Checks Comment Immutable DynamicInsert DynamicUpdate"
                    + " SelectBeforeUpdate OptimisticLocking BatchSize Cache NaturalIdCache Polymorphism Proxy"
                    + " ConcreteProxy");

    /** Of them those an entity hands to each entity that extends it, which is how the 2.x code of an abstract parent with a key had them. */
    private static final Set<String> HANDED_DOWN = names(
            "Where SQLRestriction Synchronize Check Immutable OptimisticLocking Cacheable Cache Polymorphism ConcreteProxy");

    /** Hibernate takes one of the two for a class, SQLRestriction before Where, and that of the first entity of a hierarchy. */
    private static final Set<String> FILTERS = names("Where SQLRestriction");

    private static final Set<String> JPA = names("Entity Table Inheritance DiscriminatorColumn DiscriminatorValue"
            + " SecondaryTable SecondaryTables PrimaryKeyJoinColumn PrimaryKeyJoinColumns Cacheable NamedEntityGraph"
            + " NamedEntityGraphs");

    /** The types of the two packages their arguments name. */
    private static final Set<String> ARGUMENTS = names("CacheConcurrencyStrategy OptimisticLockType PolymorphismType"
            + " ResultCheckStyle InheritanceType DiscriminatorType NamedAttributeNode NamedSubgraph NamedEntityGraph"
            + " SecondaryTable PrimaryKeyJoinColumn ForeignKey UniqueConstraint Index Check");

    /** A name of a type that stands alone, or a text, in which there is none. */
    private static final Pattern WORD = Pattern.compile("\"(?:[^\"\\\\]|\\\\.)*\"|(?<![\\w.])[A-Z]\\w*");

    /** What both packages have, for a class that imports the two on demand: with the import of its own it compiles. */
    private static final Set<String> IN_BOTH = names(
            "Cache Table NamedQuery NamedQueries NamedNativeQuery NamedNativeQueries NamedEntityGraph NamedEntityGraphs");

    private static final Pattern NAME = Pattern.compile("^\\s*@((?:\\w+\\.)*)(\\w+)");

    /** One string literal, named clause or value or not named: the SQL of a filter is in it. */
    private static final Pattern LITERAL = Pattern.compile(
            "^\\s*@[\\w.]+\\s*\\(\\s*(?:(?:clause|value)\\s*=\\s*)?\"((?:[^\"\\\\]|\\\\.)*)\"\\s*\\)\\s*$",
            Pattern.DOTALL);

    private final List<String> written = new ArrayList<String>();
    private final List<String> warnings = new ArrayList<String>();
    private String filter;

    private ClassLines() {}

    private static Set<String> names(String text) {
        return Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(text.split(" ", -1))));
    }

    /** The annotation of a line by its simple name: Where for {@code @org.hibernate.annotations.Where(...)}; "" for none. */
    public static String nameOf(String line) {
        Matcher m = NAME.matcher(line);
        return m.find() ? m.group(2) : "";
    }

    /** Whether the line belongs on the class that has the table, and not on a mapped superclass. */
    public static boolean onTheEntity(String line) {
        return ENTITY_ONLY.contains(nameOf(line));
    }

    public static boolean isFilter(String line) {
        return FILTERS.contains(nameOf(line));
    }

    /** What the DSL writes for the class, {@code @jpa:} first, then {@code @entity:}. */
    public static List<String> declared(Entity entity) {
        List<String> out = new ArrayList<String>();
        Map<String, Annotation> meta = entity.getMetaInfo().getMetaAnnotationMap();
        if (meta == null) return out;
        for (String prefix : new String[] {"jpa:", "entity:"}) {
            for (Map.Entry<String, Annotation> e : meta.entrySet()) {
                if (e.getKey().contains(prefix)) out.add(String.valueOf(e.getValue()));
            }
        }
        return out;
    }

    /**
     * The lines of an entity's class.
     *
     * @param above what it extends, the nearest first
     */
    public static ClassLines of(Entity entity, List<Entity> above) {
        ClassLines lines = new ClassLines();
        List<String> own = declared(entity);
        if (entity.getMetaInfo().hasMetaAnnotation("embeddable")) {
            lines.written.addAll(own);
            return lines;
        }
        List<Entity> frames = new ArrayList<Entity>();
        Entity root = null;
        for (Entity at : above) {
            if (!EntityTable.isFrame(at)) root = at;
            else if (root == null) frames.add(at);
        }
        if (EntityTable.isFrame(entity)) {
            // They stay: Hibernate 7 reads a filter there for a class of the developer's that extends it. Between two
            // entities it does not start with one.
            for (String line : own) if (root == null || !isFilter(line)) lines.written.add(line);
            return lines;
        }
        if (root != null) lines.ofSubclass(entity, own, frames, root);
        else lines.ofRoot(entity, own, frames);
        return lines;
    }

    /** The first entity of a hierarchy, or the only one: its own lines, and those its frames hand down. */
    private void ofRoot(Entity entity, List<String> own, List<Entity> frames) {
        Set<String> has = new HashSet<String>();
        for (String line : own) {
            written.add(line);
            has.add(nameOf(line));
            if (isFilter(line) && (filter == null || nameOf(line).equals("SQLRestriction"))) filter = line;
        }
        for (Entity frame : frames) {
            for (String line : declared(frame)) {
                if (isFilter(line)) {
                    if (filter == null) {
                        filter = line;
                        written.add(line);
                    } else if (!sameClause(filter, line)) {
                        twoFilters(entity, frame, line);
                    }
                } else if (HANDED_DOWN.contains(nameOf(line)) && has.add(nameOf(line))) {
                    written.add(line);
                }
            }
        }
    }

    /** An entity that extends another: Hibernate 6 reads no filter of it, and 7 does not start with one. */
    private void ofSubclass(Entity entity, List<String> own, List<Entity> frames, Entity root) {
        for (String line : own) {
            if (isFilter(line)) filterOfSubclass(entity, line, "", root);
            else written.add(line);
        }
        for (Entity frame : frames) {
            for (String line : declared(frame)) {
                if (isFilter(line)) filterOfSubclass(entity, line, " of its abstract parent " + name(frame), root);
            }
        }
    }

    private void twoFilters(Entity entity, Entity frame, String line) {
        String held = clauseOf(filter);
        String other = clauseOf(line);
        String both = held == null || other == null
                ? " Write one whose clause has both"
                : " Write one that has both: @jpa:SQLRestriction(\"(" + held + ") and (" + other + ")\")";
        warnings.add(name(entity) + " " + dsl(filter) + ": the row filter of its abstract parent " + name(frame) + ", "
                + dsl(line)
                + ", does not hold for it, as Hibernate takes one filter for a class and this one is nearer."
                + both + " on " + name(entity) + ".");
    }

    private void filterOfSubclass(Entity entity, String line, String of, Entity root) {
        warnings.add(
                name(entity) + " " + dsl(line) + ": the row filter" + of + " is not written, as Hibernate takes the"
                        + " filter of a hierarchy from the entity it starts with, for each entity of it, and that is "
                        + name(root) + ". Put it on " + name(root) + ", or narrow the searches of " + name(entity)
                        + " (searchCondition, elasticore-dev-guide.md).");
    }

    private static String name(Entity entity) {
        return entity.getIdentity().getName();
    }

    /** The line as the DSL has it: @jpa:Where(...). */
    private static String dsl(String line) {
        return "@jpa:" + line.trim().substring(1);
    }

    /** The SQL of a filter as it stands between the quotes, or null when it is not one string literal. */
    private static String clauseOf(String line) {
        Matcher m = LITERAL.matcher(line);
        return m.matches() ? m.group(1) : null;
    }

    private static boolean sameClause(String one, String other) {
        String clause = clauseOf(one);
        return clause != null && clause.equals(clauseOf(other));
    }

    /** The lines the generated classes of the entity have, its own first; the frames' the nearest first. */
    public List<String> written() {
        return Collections.unmodifiableList(written);
    }

    /** The row filter Hibernate reads off the entity's class; null for one that has none, or that extends an entity. */
    public String filter() {
        return filter;
    }

    /** What of the DSL does not hold, each a sentence about the entity: "Note @jpa:Where(...): ...". */
    public List<String> warnings() {
        return Collections.unmodifiableList(warnings);
    }

    /**
     * What of the lines changes which rows are read or how they are written and is JPA's alone: over MyBatis and MongoDB
     * nothing has it. Each a sentence about the entity, with what to write instead.
     */
    public List<String> unreadWithoutJpa(Entity entity, String table, boolean myBatis) {
        List<String> out = new ArrayList<String>();
        String mapper = name(entity) + "Repository.xml";
        for (String line : written) {
            String instead;
            String word = nameOf(line);
            if (isFilter(line)) {
                String clause = clauseOf(line);
                String rows = "(SELECT * FROM " + table + " WHERE "
                        + (clause == null ? "..." : clause.replace("\\\"", "\"")) + ") t";
                instead = "the rows it hides are read. "
                        + (myBatis
                                ? "Write it in <sql id=\"from\"> of " + mapper + ": " + rows
                                        + ", and in the join of each other mapper that reads " + table
                                        + " with a row that refers to it"
                                : "Narrow the searches (searchCondition, elasticore-dev-guide.md)");
            } else if (word.equals("SQLDelete") || word.equals("SoftDelete")) {
                instead = "a delete removes the row. @deleted on a time field of the entity keeps it";
            } else if (word.equals("Immutable")) {
                instead = "the rows are updated and deleted. @readonly on the entity takes the writing endpoints away";
            } else if (word.equals("OptimisticLocking")) {
                instead = "two updates of one row overwrite each other. A field with @jpa:Version refuses the second";
            } else if (STATEMENTS.contains(word)) {
                instead = "no statement has it. " + (myBatis ? "Write it in " + mapper : "Write it in your service");
            } else {
                continue;
            }
            out.add(name(entity) + " " + dsl(line) + ": it is Hibernate's and does nothing over "
                    + (myBatis ? "mode: mybatis" : "mode: mongo") + " - " + instead + ".");
        }
        return out;
    }

    /**
     * Whether unreadWithoutJpa has a sentence for the annotation of that name, on the meta line of an entity: the word
     * itself is not said again (WordPlaces). An @abstract class has none of its own; what it hands down is said of each
     * entity that extends it.
     *
     * @param name     Where, or org.hibernate.annotations.Where
     * @param frame    whether it stands on an @abstract class without a table
     * @param extended whether an entity extends that class
     */
    public static boolean saidWithoutJpa(String name, boolean frame, boolean extended) {
        String word = name.substring(name.lastIndexOf('.') + 1);
        if (frame && !(extended && HANDED_DOWN.contains(word))) return false;
        return FILTERS.contains(word)
                || STATEMENTS.contains(word)
                || word.equals("SQLDelete")
                || word.equals("SoftDelete")
                || word.equals("Immutable")
                || word.equals("OptimisticLocking");
    }

    /** What else changes a statement, of the lines moved or not. */
    private static final Set<String> STATEMENTS =
            names("SQLInsert SQLUpdate SQLSelect Loader Subselect View SecondaryTable"
                    + " SecondaryTables Filter Filters DiscriminatorFormula Formula");

    /**
     * Whether the class in the source has the line, in one or over several, its names in full or not.
     *
     * @param source a file of the developer's
     */
    public static boolean has(String source, String className, String line) {
        return above(source, className).contains(plain(line));
    }

    /** Whether the class in the source has the annotation of the line, whatever its arguments. */
    public static boolean hasSameName(String source, String className, String line) {
        return Pattern.compile("@" + nameOf(line) + "(?!\\w)")
                .matcher(above(source, className))
                .find();
    }

    /** What stands above the class, without comments and blanks. */
    private static String above(String source, String className) {
        Matcher declaration = Pattern.compile("(?m)^[^\"/*@]*\\bclass\\s+" + className + "\\b")
                .matcher(source);
        if (!declaration.find()) return "";
        return plain(source.substring(0, declaration.start())
                .replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)^\\s*//.*$", ""));
    }

    private static String plain(String text) {
        return text.replaceAll("\\s+", "").replaceAll("jakarta\\.persistence\\.|org\\.hibernate\\.annotations\\.", "");
    }

    /** The line with the names of JPA and Hibernate in full, for a class that does not import them. */
    public static String inFull(String line) {
        return inFull(line, new ArrayList<String>());
    }

    /** What a class that has the line imports for it. */
    public static List<String> imports(String line) {
        List<String> named = new ArrayList<String>();
        inFull(line, named);
        return named;
    }

    /** Of the names in the line those both packages have, in the one that is meant: Hibernate's Cache, JPA's others. */
    public static List<String> importsBesideThePackages(String line) {
        List<String> out = new ArrayList<String>();
        Matcher word = WORD.matcher(line);
        while (word.find()) {
            if (!IN_BOTH.contains(word.group())) continue;
            out.add((word.group().equals("Cache") ? "org.hibernate.annotations." : "jakarta.persistence.")
                    + word.group());
        }
        return out;
    }

    private static String inFull(String line, List<String> named) {
        Matcher m = NAME.matcher(line);
        if (!m.find() || !ENTITY_ONLY.contains(m.group(2))) return line.trim();
        String in = JPA.contains(m.group(2)) ? "jakarta.persistence." : "org.hibernate.annotations.";
        if (!m.group(1).isEmpty() && !m.group(1).equals(in)) return line.trim();
        if (m.group(1).isEmpty()) named.add(in + m.group(2));
        // A name in the arguments: InheritanceType.JOINED, @NamedAttributeNode("lines") - not one in a text.
        Matcher word = WORD.matcher(line.substring(m.end()));
        StringBuffer rest = new StringBuffer();
        while (word.find()) {
            String found = word.group();
            boolean type = ARGUMENTS.contains(found);
            if (type) named.add(in + found);
            word.appendReplacement(rest, Matcher.quoteReplacement(type ? in + found : found));
        }
        word.appendTail(rest);
        return "@" + in + m.group(2) + rest.toString().replaceAll("\\s+$", "");
    }
}
