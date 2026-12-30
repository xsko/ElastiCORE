package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.naming.PhysicalNames;
import io.elasticore.base.model.pub.rules.schema.ColumnRename;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.model.pub.rules.schema.EnumKeyCodes;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.SchemaDiff;
import io.elasticore.base.model.pub.rules.schema.SchemaWriter;
import io.elasticore.base.model.pub.rules.schema.Table;
import io.elasticore.base.model.pub.rules.schema.erd.ChartDbErd;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The project's DDL, once every domain is generated: each domain's tables -
 * a MyBatis domain's from its model, a JPA domain's from its entity sources -
 * written per database, and, with migrations on, the change since the last
 * run as a Flyway migration per database.
 *
 * <pre>
 * src/main/resources/db/schema-{db}.sql                       every table, regenerated
 * src/main/resources/db/migration/{db}/V{time}__{what}.sql   written once, then the developer's
 * src/main/resources/db/migration/schema-state.json          the schema the migrations build
 * </pre>
 * A domain with {@code ddl.separate: true} has the same under db/{domain}/.
 * The full schema is a generated file like any other; a migration is written
 * once and never again - Flyway checks what it ran - and the state file says
 * what the migrations have built, so the next change of the model is a
 * migration from it. Commit both.
 */
final class DdlRun {

    /** One domain's part: its name, its settings, and where its tables come from. */
    static final class Part {
        final String domain;
        final io.elasticore.base.model.ECoreModel model;
        final DdlConfig config;
        final String root;
        /** A MyBatis domain's entities; null for a JPA one, whose tables are read off its entity package. */
        final List<EntitySpec> mybatis;
        final String entityPackage;
        /** The model's entities, each with a source in the entity package once the code is generated. */
        final List<String> entities;
        /** Whether an entity of the domain declares @Index: its columns are checked against the table's. */
        final boolean indexed;

        /** Whether its entities are written into a module the run was not told about: its tables cannot be read. */
        boolean notWritten;

        /** The members its aggregates bind (MyBatisSql.aggregateBoundaries); null where the domain rules bind none. */
        Set<String> members;

        Part(
                String domain,
                io.elasticore.base.model.ECoreModel model,
                DdlConfig config,
                String root,
                List<EntitySpec> mybatis,
                String entityPackage,
                List<String> entities,
                boolean indexed) {
            this.domain = domain;
            this.model = model;
            this.config = config;
            this.root = root;
            this.mybatis = mybatis;
            this.entityPackage = entityPackage;
            this.entities = entities;
            this.indexed = indexed;
        }

        /** The same domain, its DDL under another module's root. */
        Part at(String root) {
            Part p = new Part(domain, model, config, root, mybatis, entityPackage, entities, indexed);
            p.notWritten = notWritten;
            p.members = members;
            return p;
        }

        /** The tables of a MyBatis domain's entities; the types they name are looked up from this domain. */
        Schema tables() {
            // The domain generated last set its own: read with those, a root here would be refused and lose its table.
            io.elasticore.base.model.pub.rules.mybatis.MyBatisSql.aggregateBoundaries(members);
            return io.elasticore.base.model.core.BaseECoreModelContext.workingOn(
                    model, () -> io.elasticore.base.model.pub.rules.mybatis.MyBatisTables.of(mybatis));
        }
    }

    /** What writes a generated (stamped, regenerable) file under a root. */
    interface Writer {
        void write(String root, String relativeDir, String fileName, String extension, String content);
    }

    private final List<Part> parts;
    private final String projectRoot;
    private final List<String> sourceRoots;
    private final Writer writer;
    private final List<String> messages = new ArrayList<String>();

    DdlRun(List<Part> parts, String projectRoot, List<String> sourceRoots, Writer writer) {
        this.parts = parts;
        this.projectRoot = projectRoot;
        this.sourceRoots = sourceRoots;
        this.writer = writer;
    }

    List<String> messages() {
        return messages;
    }

    /** Set: the migrations and the state are handed here instead of being written (elcoreValidate). */
    private java.util.function.BiConsumer<File, String> dry;

    void dry(java.util.function.BiConsumer<File, String> instead) {
        this.dry = instead;
    }

    /** The modules the run was not told about: a schema that holds their tables is not written from the others'. */
    private LeftOutModules leftOut;

    void leftOut(LeftOutModules modules) {
        this.leftOut = modules;
    }

    /** The naming dictionary's names (elasticore { naming }); null without one. */
    private PhysicalNames names;

    void names(PhysicalNames given) {
        this.names = given;
    }

    /** The columns the generator calls otherwise since 3.1 (NamedColumns): a migration renames them. */
    private List<ColumnRename> renamed = new ArrayList<ColumnRename>();

    void renamed(List<ColumnRename> columns) {
        this.renamed = columns;
    }

    /** What the enumerations keep for their constants (EnumKeys): a key that is one had the number of its constant before. */
    private Map<String, List<String>> enumCodes = java.util.Collections.emptyMap();

    void enumCodes(Map<String, List<String>> codes) {
        this.enumCodes = codes;
    }

    /** The references that are required though their class does not say so (SpecFactory.requiredByTheirKeys). */
    private Set<String> required = java.util.Collections.emptySet();

    void required(Set<String> references) {
        this.required = references;
    }

    /** The columns that hold one of these keys ({@code Topic.kind}), an enumeration, as the JPA sources have them. */
    EnumKeyCodes enumKeys(Set<String> keys) {
        JpaSchemaReader jpa = reader(false);
        return EnumKeyCodes.in(jpa.schema(jpa.entityClasses()), (t, c) -> keys.contains(c.enumKey.toString()));
    }

    /** The sources that go with this run: no table is read off them. */
    private Set<File> going = new java.util.HashSet<File>();

    void without(Set<File> sources) {
        this.going = sources;
    }

    private boolean upperCase() {
        return names != null && names.upperCase();
    }

    /** The schema as it is written; the state keeps lower case. */
    private Schema cased(Schema schema) {
        return upperCase() ? schema.upperCase() : schema;
    }

    /** Set (elcoreDdl --erd): each group's schema is written as ChartDB diagrams into this directory, and no DDL. */
    private File erdDir;

    private String erdName;

    /**
     * The diagrams are written instead of the DDL, from the schema it is written from.
     *
     * @param dir where to: {name}/{db}.json for the project's tables, {domain}/{db}.json for a domain
     *     with a database of its own - one for each database the group's DDL is written for
     * @param name the project's name
     */
    void erd(File dir, String name) {
        this.erdDir = dir;
        this.erdName = name;
    }

    /** A group of domains in one database: the project's, or one separate domain's. */
    private static final class Group {
        final String name;
        final String root;
        final String dir;
        final Set<Database> databases = new LinkedHashSet<Database>();
        boolean migration;
        final List<Part> parts = new ArrayList<Part>();

        Group(String name, String root, String dir) {
            this.name = name;
            this.root = root;
            this.dir = dir;
        }
    }

    /**
     * The migrations not committed yet made into one for each database, in each group that writes them
     * (elcoreDdl --squash). From the states alone: no table is read, and no DDL is written.
     */
    void squash(DdlConfig project) throws IOException {
        List<File> histories = new ArrayList<File>();
        for (Group g : groups(project).values()) if (g.migration) histories.add(migrationDir(g));
        MigrationSquash squash = new MigrationSquash(new File(projectRoot), versionAfter(histories), upperCase());
        boolean any = false;
        for (Group g : groups(project).values()) {
            if (!g.migration) continue;
            any = true;
            boolean comments = true;
            for (Part p : g.parts) comments &= p.config.comments;
            squash.plan(migrationDir(g), g.name, comments);
        }
        if (!any) {
            problems.add("[elcore3] ddl: no migration is written for this project (elasticore { ddl { migration ="
                    + " 'flyway' } }) - there is nothing to squash");
        }
        squash.apply();
        problems.addAll(squash.problems());
        messages.addAll(squash.messages());
    }

    private static File migrationDir(Group g) {
        return new File(g.root, "src/main/resources/" + g.dir + "/migration");
    }

    void run(DdlConfig project) throws IOException {
        Map<String, Group> groups = groups(project);
        if (groups.isEmpty()) return;

        JpaSchemaReader reader = null;
        boolean anyJpa = false;
        for (Part p : parts) anyJpa |= p.config.enabled() && p.mybatis == null;
        if (anyJpa) {
            boolean oracle = false;
            for (Group g : groups.values()) oracle |= g.databases.contains(Database.ORACLE);
            reader = reader(oracle);
        }
        // Each JPA domain's entities are the ones in its entity package; an
        // entity in none - the outbox, a class written by hand - is mapped by
        // Hibernate all the same, and goes with the project's tables.
        // Each entity belongs to the domain whose entity package holds it most closely - a domain the DDL
        // leaves out (ddl: false) keeps its entities out with it.
        Set<String> assigned = new java.util.HashSet<String>();
        Map<Part, List<String>> entitiesOf = entitiesOf(reader, assigned);
        for (Map.Entry<String, Group> en : groups.entrySet()) {
            Group g = en.getValue();
            Schema schema = new Schema().oracleVersion(project.oracleVersion);
            Map<String, String> domains = new LinkedHashMap<String, String>();
            for (Part p : g.parts) {
                Schema part;
                try {
                    part = p.mybatis != null ? p.tables() : reader.schema(entitiesOf.get(p));
                } catch (IllegalArgumentException e) {
                    problems.add("[elcore3] ddl: " + p.domain + "." + e.getMessage());
                    return;
                }
                // A MyBatis domain's outbox has no entity to read its table off: the outbox rules name it.
                String outbox = p.mybatis == null ? null
                        : io.elasticore.base.model.pub.rules.mybatis.MyBatisTables.outboxOf(p.domain);
                if (outbox != null) {
                    part.table(io.elasticore.base.model.pub.rules.mybatis.MyBatisTables.outbox(outbox,
                            p.domain + " outbox"));
                }
                for (Schema.Sequence s : part.sequences()) schema.sequence(s);
                for (Table t : part.tables()) {
                    schema.table(comments(t, p.config.comments));
                    // The domain each table is drawn in: only for the diagrams.
                    if (erdDir == null) continue;
                    String domain = domainOf(t, p);
                    if (domain != null && !domains.containsKey(t.name)) domains.put(t.name, domain);
                }
            }
            if (en.getKey().isEmpty() && reader != null) {
                List<String> rest = new ArrayList<String>();
                for (String fqcn : reader.entityClasses()) if (!assigned.contains(fqcn)) rest.add(fqcn);
                if (!rest.isEmpty()) {
                    Schema part = reader.schema(rest);
                    for (Schema.Sequence s : part.sequences()) schema.sequence(s);
                    for (Table t : part.tables()) schema.table(comments(t, project.comments));
                }
            }
            if (holdsLeftOut(g, schema, project)) {
                // The diagrams are drawn of what the run knows; the DDL and the history stay as they are.
                for (Database db : g.databases) writer.write(g.root, g.dir, schemaName(db), "sql", null);
                if (erdDir == null) continue;
            }
            dropForeignKeysLeaving(schema, g);
            if (!sourcesRead(schema, g) || !classesNamed(schema, g)) continue;
            if (schema.isEmpty() || !commentsFit(schema, g)) continue;
            if (erdDir != null) writeErd(g, en.getKey().isEmpty() ? erdName : g.name, schema, domains);
            else write(g, schema);
        }
        if (reader != null) {
            for (String w : reader.warnings()) messages.add("[elcore3] ddl: " + w);
        }
    }

    /**
     * Whether what was written for this database holds tables of a module the run was not told about: the state of
     * the migrations, which names the entity of each table, or - where there is none - the full schema, once it would
     * lose a table. Written from the modules the run knows, the state would forget theirs, and the next whole run
     * would create them again on a database that has them. An entity of theirs that is written into a module the run
     * knows is read, but not all it needs: an enumeration of its may be in the module left out.
     */
    private boolean holdsLeftOut(Group g, Schema schema, DdlConfig project) throws IOException {
        if (leftOut == null) return false;
        for (Part p : g.parts) if (p.notWritten) return true;
        // A database of its own is under the domain's own module (ddl.separate): only the project's holds another's.
        if (!g.dir.equals("db")) return false;
        for (Table t : schema.tables()) if (leftOut.madeTable(t.source)) return true;
        File stateFile = new File(migrationDir(g), "schema-state.json");
        if (stateFile.isFile()) {
            Schema state;
            try {
                state = Schema.fromJson(new String(Files.readAllBytes(stateFile.toPath()), StandardCharsets.UTF_8));
            } catch (RuntimeException unreadable) {
                return false; // said where the migration would be written
            }
            for (Table t : state.tables()) {
                if (leftOut.madeTable(t.source)) return true;
                if (schema.table(t.name) == null && leftOut.hasEntityOf(t.source, project)) return true;
            }
            return false;
        }
        // Started from the model over a database that is there: from a part of it, the rest would be created again.
        if (g.migration && baseline()) return leftOut.writesDdl(project);
        for (Database db : g.databases) {
            File file = new File(g.root, "src/main/resources/" + g.dir + "/" + schemaName(db) + ".sql");
            if (!file.isFile()) continue;
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            java.util.regex.Matcher m = CREATE_TABLE.matcher(text);
            while (m.find()) {
                String table = m.group(1).toLowerCase(Locale.ROOT);
                if (schema.table(table) != null) continue;
                if (leftOut.writesDdl(project) || leftOut.hasEntityIn(table, project)) return true;
            }
        }
        return false;
    }

    static final java.util.regex.Pattern CREATE_TABLE = java.util.regex.Pattern.compile("(?m)^CREATE TABLE (\\S+)");

    /**
     * The full schemas a run would write, one per database of each group, handed to the writer with no text:
     * where they go, known without reading a table. elcoreMigrationCheck, which does not run the DDL, passes
     * these over (issue 448).
     */
    void schemaFiles(DdlConfig project) {
        for (Group g : groups(project).values()) {
            for (Database db : g.databases) writer.write(g.root, g.dir, schemaName(db), "sql", null);
        }
    }

    /** The full schema's file name for a database, without its extension. */
    private static String schemaName(Database db) {
        return "schema-" + db.id;
    }

    /** The domains the DDL is written for, by the database they go to: the project's ("") or a separate one's. */
    private Map<String, Group> groups(DdlConfig project) {
        Map<String, Group> groups = new LinkedHashMap<String, Group>();
        for (Part p : parts) {
            if (!p.config.enabled()) continue;
            Group g;
            if (p.config.separate) {
                // A domain of several models: one history for all of them.
                g = groups.get("separate:" + p.domain);
                if (g == null) {
                    g = new Group(p.domain, p.root, "db/" + p.domain);
                    groups.put("separate:" + p.domain, g);
                }
                g.databases.addAll(p.config.databases);
                g.migration |= p.config.migration;
            } else {
                g = groups.get("");
                if (g == null) {
                    g = new Group("the project", projectRoot, "db");
                    groups.put("", g);
                    if (project.enabled()) {
                        g.databases.addAll(project.databases);
                        g.migration = project.migration;
                    }
                }
                if (!project.enabled()) {
                    g.databases.addAll(p.config.databases);
                    g.migration |= p.config.migration;
                } else {
                    if (!new LinkedHashSet<Database>(p.config.databases).equals(g.databases)) {
                        messages.add(String.format(
                                "[elcore3] ddl: domain %s names other databases than the project's, in the"
                                        + " project's schema - its tables are written for %s (ddl.separate: true for a database of its own)",
                                p.domain, ids(g.databases)));
                    }
                    if (p.config.migration != g.migration) {
                        messages.add(String.format(
                                "[elcore3] ddl: domain %s's ddl.migration is not the project's, whose history"
                                        + " it is in - the project's (%s) holds; ddl.separate: true for a history of its own",
                                p.domain, g.migration ? "flyway" : "none"));
                    }
                }
            }
            g.parts.add(p);
        }
        return groups;
    }

    /**
     * The domain a table is drawn in. A MyBatis domain's tables are its own; a JPA domain's schema also
     * names the table of an entity it refers to, so there a table is of the domain whose entity package
     * holds the class it was read off most closely - none for Envers' revision table.
     */
    private String domainOf(Table t, Part from) {
        if (from.mybatis != null) return from.domain;
        Part owner = null;
        for (Part p : parts) {
            if (p.entityPackage == null || p.entityPackage.isEmpty()) continue;
            if (!t.source.startsWith(p.entityPackage + ".")) continue;
            if (owner == null || p.entityPackage.length() > owner.entityPackage.length()) owner = p;
        }
        return owner == null ? null : owner.domain;
    }

    /** The group's schema as a ChartDB diagram for each database its DDL is written for, in that database's types. */
    private void writeErd(Group g, String name, Schema schema, Map<String, String> domains) throws IOException {
        Map<String, String> areas = new LinkedHashMap<String, String>();
        for (Table t : schema.tables()) {
            areas.put(upperCase() ? t.name.toUpperCase(Locale.ROOT) : t.name, domains.get(t.name));
        }
        File dir = new File(erdDir, name.replaceAll("[^A-Za-z0-9._-]", "_"));
        Files.createDirectories(dir.toPath());
        for (Database db : g.databases) {
            File file = new File(dir, db.id + ".json");
            Files.write(
                    file.toPath(),
                    ChartDbErd.write(name, cased(schema), db, areas).getBytes(StandardCharsets.UTF_8));
            System.out.println("    erd          " + relative(file) + "  WROTE");
        }
    }

    /** The JPA domains' entity sources, read once - for the DDL and for the index check. */
    private JpaSchemaReader reader;

    private JpaSchemaReader reader(boolean oracle) {
        if (reader != null) return reader;
        List<File> resources = new ArrayList<File>();
        for (String d : new LinkedHashSet<String>(sourceRoots)) resources.add(new File(d, "src/main/resources"));
        reader = new JpaSchemaReader()
                .forOracle(oracle)
                .readSettings(resources)
                .enumCodes(enumCodes)
                .required(required)
                .without(going)
                .read(roots());
        // A domain mapped in XML (mapping: xml) says it in orm.xml, which Hibernate reads too.
        for (String d : new LinkedHashSet<String>(sourceRoots)) {
            reader.readOrmXml(new File(d, "src/main/resources/META-INF/orm.xml"));
        }
        return reader;
    }

    /** Each JPA part's entity classes - those its entity package holds most closely; the ones placed go in assigned. */
    private Map<Part, List<String>> entitiesOf(JpaSchemaReader reader, Set<String> assigned) {
        Map<Part, List<String>> entitiesOf = new LinkedHashMap<Part, List<String>>();
        for (Part p : parts) entitiesOf.put(p, new ArrayList<String>());
        if (reader == null) return entitiesOf;
        for (String fqcn : reader.entityClasses()) {
            String pkg = fqcn.substring(0, fqcn.lastIndexOf('.'));
            Part owner = null;
            for (Part p : parts) {
                if (p.entityPackage == null || p.entityPackage.isEmpty()) continue;
                if (!pkg.equals(p.entityPackage) && !pkg.startsWith(p.entityPackage + ".")) continue;
                if (owner == null || p.entityPackage.length() > owner.entityPackage.length()) owner = p;
            }
            if (owner == null) continue;
            assigned.add(fqcn);
            if (owner.mybatis == null) entitiesOf.get(owner).add(fqcn);
        }
        return entitiesOf;
    }

    /**
     * An @Index naming a column its table does not have is said, whether or not a DDL is written:
     * Hibernate's schema creation fails on it and the entity's table is missing at run time. A JPA
     * domain's tables are read off its entity sources - the columns as they are generated for this
     * architecture, references and embedded values included; a MyBatis domain's indexes are only in
     * the DDL it writes, so it is checked when it writes one.
     */
    void checkIndexes() {
        boolean anyJpa = false;
        for (Part p : parts) anyJpa |= p.indexed && p.mybatis == null;
        JpaSchemaReader jpa = anyJpa ? reader(false) : null;
        Map<Part, List<String>> entitiesOf = entitiesOf(jpa, new java.util.HashSet<String>());
        for (Part p : parts) {
            if (!p.indexed) continue;
            Schema schema;
            if (p.mybatis != null) {
                if (!p.config.enabled()) continue;
                schema = p.tables();
            } else {
                if (entitiesOf.get(p).isEmpty()) continue;
                schema = jpa.schema(entitiesOf.get(p));
            }
            messages.addAll(unknownIndexColumns(p.domain, schema));
        }
    }

    /** One message per index of the schema that names a column its table does not have. */
    static List<String> unknownIndexColumns(String domain, Schema schema) {
        List<String> out = new ArrayList<String>();
        for (Table t : schema.tables()) {
            List<String> columns = new ArrayList<String>();
            for (io.elasticore.base.model.pub.rules.schema.Column c : t.columns()) columns.add(c.name);
            for (Table.Index i : t.indexes()) {
                for (String missing : i.columns) {
                    if (t.column(missing) != null) continue;
                    // A reference's column is its name and the key's (product_product_code for product_code).
                    List<String> near = new ArrayList<String>();
                    for (String c : columns) if (c.endsWith("_" + missing)) near.add(c);
                    String entity = t.source.substring(t.source.lastIndexOf('.') + 1);
                    out.add(String.format(
                            "[%s] %s @Index(%s): %s has no column %s%s - creating the table fails on it; name the"
                                    + " columns as the table has them: %s",
                            domain,
                            entity,
                            i.name,
                            t.name,
                            missing,
                            near.isEmpty() ? "" : " (perhaps " + String.join(" or ", near) + ")",
                            String.join(", ", columns)));
                }
            }
        }
        return out;
    }

    /**
     * A table says what its columns hold only with ddl comments on for its domain: off, what the
     * readers found is left out, so the DDL, the migrations and the state are what they were.
     */
    private static Table comments(Table t, boolean on) {
        t.comments(on);
        if (on) return t;
        for (io.elasticore.base.model.pub.rules.schema.Column c : t.columns()) {
            if (c.comment != null) t.replace(c.comment(null));
        }
        return t;
    }

    /**
     * A JPA domain's tables are read off its entity sources. Before the code is generated - elcoreDdl run
     * first - an entity has no source, or only the class written by hand without its generated base, and
     * its table would be left out or written with no column. That stops the run, naming them; nothing is
     * written for the group.
     */
    private boolean sourcesRead(Schema schema, Group g) {
        List<String> missing = new ArrayList<String>();
        for (Part p : g.parts) {
            // A MyBatis domain's tables come from its model, not from sources.
            if (p.mybatis != null || p.entityPackage == null || p.notWritten) continue;
            String dir = p.entityPackage.replace('.', '/');
            for (String name : p.entities) {
                if (!hasSource(dir + "/" + name)) missing.add(p.domain + "." + name);
            }
        }
        List<String> empty = new ArrayList<String>();
        for (Table t : schema.tables()) if (t.columns().isEmpty()) empty.add(t.name + " (" + t.source + ")");
        List<String> why = new ArrayList<String>();
        if (!missing.isEmpty()) why.add("no source for " + String.join(", ", missing));
        if (!empty.isEmpty()) why.add("no column read for " + String.join(", ", empty));
        // An entity whose source does not parse looks like one taken out: its table would be dropped.
        List<String> unread = new ArrayList<String>();
        for (Part p : g.parts) {
            if (p.mybatis != null || reader == null || !unread.isEmpty()) continue;
            unread.addAll(reader.unread());
        }
        if (!unread.isEmpty()) {
            problems.add(String.format(
                    "[elcore3] ddl: the tables are read off the entity sources, and %s cannot be read - correct the"
                            + " source; nothing was written for %s",
                    String.join(", ", unread), g.name));
            return false;
        }
        if (why.isEmpty()) return true;
        problems.add(String.format(
                "[elcore3] ddl: the tables are read off the generated entity sources, and %s - run elcore3 first;"
                        + " nothing was written for %s",
                String.join("; ", why), g.name));
        return false;
    }

    /** The fields of the group whose classes have the column of before: {@code Member.role}. */
    private final Set<String> behind = new java.util.TreeSet<String>();

    /**
     * Marks where the enumerations' values were and are (ColumnRename). elcoreDdl as the first run after the upgrade reads
     * classes that have them where they were: a migration by the model's names would be for others, so none is written.
     */
    private boolean classesNamed(Schema schema, Group g) {
        behind.clear();
        for (ColumnRename r : renamed) {
            for (Table t : schema.tables()) {
                if (r.mark(t)) behind.add(r.toString());
            }
        }
        schema.enumColumnsAsMarked();
        if (behind.isEmpty() || !Boolean.getBoolean("elasticore.ddl.only")) return true;
        problems.add(String.format(
                "[elcore3] ddl: the tables are read off the generated entity sources, and those of %s have the column of"
                        + " before 3.1 - run elcore3 first; nothing was written for %s",
                String.join(", ", behind), g.name));
        return false;
    }

    /**
     * A column the reader left out - its type has no column type, a type that did not resolve most
     * often - while the migration history holds it (issue 447). The migration would drop it, the state
     * forget it, and the run after the type is fixed add it again, which a database that has it refuses.
     * No migration is written for the group and the state stays as it is, said as a warning: the build
     * of the code fails on the type anyway, and a column never in the history is not held back.
     */
    private boolean columnsRead(Schema schema, Schema state, File stateFile, Group g) {
        if (reader == null || reader.leftOutColumns().isEmpty()) return true;
        List<String> held = new ArrayList<String>();
        for (Map.Entry<String, String> left : reader.leftOutColumns().entrySet()) {
            for (Table t : schema.tables()) {
                Table was = state.table(t.name);
                if (was == null || was.column(left.getValue()) == null || t.column(left.getValue()) != null) continue;
                held.add(left.getKey() + " (" + t.name + "." + left.getValue() + ")");
                break;
            }
        }
        if (held.isEmpty()) return true;
        messages.add(String.format(
                "[elcore3] ddl: %s has no column type, so its column was not read, and %s holds it - a migration now"
                        + " would drop it; no migration was written for %s and the state is as it was. Fix the type"
                        + " and build again",
                String.join(", ", held), relative(stateFile), g.name));
        return false;
    }

    /**
     * A history written before the naming dictionary, with other words in it, or with one the build has no more, holds
     * the tables under other names. A migration from it would make every table again, empty, beside the one with the
     * rows: none is written, and the run stops with what to rename.
     */
    private boolean namesKept(Schema schema, Schema state, File stateFile, Group g) {
        PhysicalNames.Renames r = PhysicalNames.renamed(names, state, schema);
        if (r.renamed().isEmpty()) return true;
        // Started again from the model, the state has what is new too: the migration of the project has to make it.
        String more = r.added().isEmpty() && r.gone().isEmpty()
                ? ""
                : "; no pair was found for "
                        + (r.gone().isEmpty() ? "" : String.join(", ", r.gone()) + " of the history")
                        + (r.gone().isEmpty() || r.added().isEmpty() ? "" : " and ")
                        + (r.added().isEmpty() ? "" : String.join(", ", r.added()) + " of the model")
                        + ", which that migration has to rename or make too";
        problems.add(String.format(
                "[elcore3] ddl: %s: %s - a migration from it would make them again, empty, so none was written for %s."
                        + " Rename them in a migration of your own%s, with their sequences ({table}_seq) if they have any%s;"
                        + " then delete the state file and build once with -PddlBaseline",
                String.format(
                        names != null
                                ? "the naming dictionary renames tables and columns %s holds"
                                : "the build has no naming dictionary any more, which renames tables and columns %s holds",
                        relative(stateFile)),
                String.join("; ", r.renamed()),
                g.name,
                r.crossed() ? " (a new name here is another's old one: go over a name in between)" : "",
                more));
        return false;
    }

    /** Whether a class has a Java or Kotlin source under a source root of the run. */
    private boolean hasSource(String path) {
        for (File root : roots()) {
            for (String ext : new String[] {".java", ".kt"}) {
                if (new File(root, path + ext).isFile()) return true;
            }
        }
        return false;
    }

    /** A comment longer than a database keeps stops the run, each one said; nothing is written for the group. */
    private boolean commentsFit(Schema schema, Group g) {
        boolean fit = true;
        for (Table t : schema.tables()) {
            for (io.elasticore.base.model.pub.rules.schema.Column c : t.columns()) {
                if (c.comment == null) continue;
                for (Database db : g.databases) {
                    int bytes = db.commentBytes(c.comment);
                    if (db.commentLimit() == 0 || bytes <= db.commentLimit()) continue;
                    problems.add(String.format(
                            "[elcore3] ddl: the label of %s.%s is %d bytes, more than %s keeps in a"
                                    + " comment (%d) - shorten it; nothing was written for %s",
                            t.name, c.name, bytes, db.title, db.commentLimit(), g.name));
                    fit = false;
                }
            }
        }
        return fit;
    }

    private List<File> roots() {
        Set<String> dirs = new LinkedHashSet<String>(sourceRoots);
        List<File> out = new ArrayList<File>();
        for (String d : dirs) {
            out.add(new File(d, "src/main/java"));
            out.add(new File(d, "src/main/kotlin"));
        }
        return out;
    }

    /** A foreign key to a table of another database cannot be: it is left out, and said. */
    private void dropForeignKeysLeaving(Schema schema, Group g) {
        for (Table t : schema.tables()) {
            List<Table.ForeignKey> keep = new ArrayList<Table.ForeignKey>();
            boolean dropped = false;
            for (Table.ForeignKey fk : t.foreignKeys()) {
                if (schema.table(fk.table) != null) keep.add(fk);
                else {
                    dropped = true;
                    messages.add(String.format("[elcore3] ddl: %s.%s points at %s, which is not in %s's database - no foreign key",
                            t.name, String.join(",", fk.columns), fk.table, g.name));
                }
            }
            if (dropped) {
                Table copy = new Table(t.name, t.source).comments(t.comments()).list(t.list());
                for (io.elasticore.base.model.pub.rules.schema.Column c : t.columns()) copy.column(c);
                copy.primaryKey(t.primaryKey());
                for (Table.ForeignKey fk : keep) copy.foreignKey(fk);
                for (Table.Index i : t.indexes()) copy.index(i);
                schema.replace(copy);
            }
        }
    }

    private void write(Group g, Schema schema) throws IOException {
        for (Database db : g.databases) {
            String body = "-- The tables of " + g.name + ", for " + db.title(schema.oracleVersion()) + ".\n"
                    + "-- Generated by ElastiCORE from the model, in the column types that database's Hibernate dialect would\n"
                    + "-- choose. Run it with spring.sql.init.schema-locations on an empty database"
                    + (g.migration ? "; the migrations in migration/ build the same, step by step." : ".") + "\n\n"
                    + SchemaWriter.body(cased(schema), db) + "\n";
            writer.write(g.root, g.dir, schemaName(db), "sql", body);
        }
        if (!g.migration) return;
        if (names != null) schema.withoutNaming().putAll(names.without(schema));

        File dir = migrationDir(g);
        File stateFile = new File(dir, "schema-state.json");
        Schema state = new Schema();
        if (stateFile.isFile()) {
            try {
                state = Schema.fromJson(new String(Files.readAllBytes(stateFile.toPath()), StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                // A merge that left its markers in, most likely: two branches each wrote a migration.
                problems.add(String.format(
                        "[elcore3] ddl: %s cannot be read (%s) - after a merge of two branches that each"
                                + " wrote migrations, keep the migrations of both, delete the state and build once with -PddlBaseline:"
                                + " it starts from the model of both; no migration was written",
                        relative(stateFile), e.getMessage()));
                return;
            }
            if (schema.enumColumns() && !state.enumColumns() && !behind.isEmpty()) {
                messages.add(String.format(
                        "[elcore3] ddl: %s stayed in the column of before 3.1, since the class says so (an edit of yours?),"
                                + " and this migration, which gives the others their names, is written once - rename it"
                                + " yourself when the class changes",
                        String.join(", ", behind)));
            }
            schema.enumColumnsAsIn(state);
            if (!columnsRead(schema, state, stateFile, g)) return;
            if (!namesKept(schema, state, stateFile, g)) return;
        }
        schema.enumKeysAsIn(state);
        boolean baseline = baseline();
        // A history of the project's own straight in migration/ - Spring Boot's default location,
        // classpath:db/migration - is read by Flyway with the folders under it: with more than one
        // database, each database's migrations would run on the other. Whether or not a state is there
        // yet - a database added after the baseline is the same mistake.
        String ownFile = ownHistoryFile(dir);
        boolean ownHistory = ownFile != null;
        if (ownHistory && g.databases.size() > 1) {
            String location = "classpath:" + g.dir + "/migration";
            problems.add(String.format(
                    "[elcore3] ddl: %s holds a Flyway history of the project's own (%s), and %s"
                            + " reads the folders under it - with %s, each database's migrations would run on the other."
                            + " Move the history into %s/{db}/ for each database and point spring.flyway.locations at"
                            + " %s/{vendor} - or, if Flyway no longer reads %s there, move %s out of it; no migration"
                            + " was written",
                    relative(dir),
                    ownFile,
                    location,
                    ids(g.databases),
                    relative(dir),
                    location,
                    relative(dir),
                    ownFile));
            return;
        }
        if (!stateFile.isFile()) {
            for (Database db : Database.values()) {
                if (!hasMigrations(new File(dir, db.id))) continue;
                if (baseline) {
                    // The project's own history built the tables: the state starts from the model, with no init.
                    startFromTheModel(stateFile, schema, g);
                    messages.add(String.format("[elcore3] ddl: %s starts from the model as it is - check that the database"
                            + " matches it; the next change is a migration", relative(stateFile)));
                    return;
                }
                // The state lost while migrations remain: every table would be "new" again, and Flyway refuse it.
                problems.add(String.format("[elcore3] ddl: %s holds migrations but no schema-state.json - restore it from"
                        + " version control, or, for a Flyway history of the project's own that the database is already"
                        + " up to the model with, build once with -PddlBaseline; no migration was written", relative(dir)));
                return;
            }
            // That history with one database: a first migration in migration/{db}/ would run after it
            // and create every table again.
            if (ownHistory) {
                String location = "classpath:" + g.dir + "/migration";
                if (baseline) {
                    startFromTheModel(stateFile, schema, g);
                    messages.add(String.format(
                            "[elcore3] ddl: %s starts from the model as it is, after the history beside"
                                    + " it - check that the database matches it; the next change is a migration in %s/%s/, which"
                                    + " %s reads too",
                            relative(stateFile),
                            relative(dir),
                            g.databases.isEmpty()
                                    ? "{db}"
                                    : g.databases.iterator().next().id,
                            location));
                    return;
                }
                problems.add(String.format(
                        "[elcore3] ddl: %s holds a Flyway history of the project's own - a first"
                                + " migration in a folder under it would create every table again, since %s reads the folders"
                                + " under it. For a database already up to the model, build once with -PddlBaseline; no migration"
                                + " was written",
                        relative(dir), location));
                return;
            }
        }
        for (String had : state.databases()) {
            Database d = Database.of(had);
            if (d == null || !g.databases.contains(d)) {
                messages.add(String.format("[elcore3] ddl: %s is no longer among the databases - its migrations stop here",
                        had));
            }
        }

        String version = versionAfter(java.util.Collections.singletonList(dir));
        io.elasticore.base.model.pub.rules.base.ServiceAccessRules.loginsToReview(schema);
        List<SchemaDiff.Change> changes = SchemaDiff.between(cased(state), cased(schema));
        Map<File, String> planned = new LinkedHashMap<File, String>();
        for (Database db : g.databases) {
            File vendorDir = new File(dir, db.id);
            if (!state.databases().contains(db.id)) {
                if (hasMigrations(vendorDir)) {
                    // Its history stopped when it left the list; starting it again over the old would fail.
                    problems.add(String.format("[elcore3] ddl: %s already holds migrations, but the state does not follow"
                            + " %s - it was taken out of the databases and put back. Bring its history up to the model by"
                            + " hand, then add \"%s\" to databases in schema-state.json", relative(vendorDir), db.id, db.id));
                    return;
                }
                // A database the history has not started for starts from what the model is now.
                planned.put(new File(vendorDir, initName(version)), initText(g.name, cased(schema), db));
            } else if (!SchemaDiff.on(changes, db).isEmpty()) {
                // A change for other databases only is not in this one's history.
                List<SchemaDiff.Change> mine = SchemaDiff.on(changes, db);
                planned.put(new File(vendorDir, changeName(version, mine)), changeText(g.name, mine, schema, db));
            }
        }
        if (planned.isEmpty() && state.databases().equals(idSet(g.databases))) return;
        // Flyway takes one migration of a version: a file of this second already there, whatever it says, is refused.
        // Writing nothing, a check has no version to clash with.
        for (File f : dry != null ? new ArrayList<File>() : new ArrayList<File>(planned.keySet())) {
            String[] names = f.getParentFile().list();
            if (names == null) continue;
            for (String n : names) {
                if (n.startsWith("V" + version + "__")) {
                    problems.add(String.format("[elcore3] ddl: %s/%s has this run's version already - no migration was"
                            + " written; build again", relative(f.getParentFile()), n));
                    return;
                }
            }
        }
        String before = MigrationSquash.stateHash(stateFile);
        // Every migration, then the state: a run that stops between leaves no migration the state does not follow.
        List<File> written = new ArrayList<File>();
        if (dry != null) {
            for (Map.Entry<File, String> en : planned.entrySet()) {
                dry.accept(en.getKey(), en.getValue());
                System.out.println("    migration    " + relative(en.getKey()) + "  WROTE");
            }
            schema.keepTakenOver(state);
            writeState(stateFile, schema, g);
            return;
        }
        try {
            for (Map.Entry<File, String> en : planned.entrySet()) {
                Files.createDirectories(en.getKey().getParentFile().toPath());
                Files.write(en.getKey().toPath(), en.getValue().getBytes(StandardCharsets.UTF_8));
                written.add(en.getKey());
                System.out.println("    migration    " + relative(en.getKey()) + "  WROTE");
            }
            // A name taken over stays so while the model still has a key or an index by it.
            schema.keepTakenOver(state);
            writeState(stateFile, schema, g);
        } catch (IOException e) {
            for (File f : written) Files.deleteIfExists(f.toPath());
            throw e;
        }
        // What was written, and from which state: elcoreDdl --squash tells by it what it may replace.
        MigrationSquash.record(new File(projectRoot), stateFile, before, planned);
        if (!planned.isEmpty()) messages.addAll(reviews(changes, g.databases, relative(dir), version));
    }

    /** The first migration of a database's history: its name, and every table as the model has it. */
    static String initName(String version) {
        return "V" + version + "__init.sql";
    }

    static String initText(String name, Schema schema, Database db) {
        return "-- The tables of " + name + ", for " + db.title(schema.oracleVersion())
                + ": the first migration of its history.\n"
                + "-- Written by ElastiCORE; yours from now on - it is never written again.\n\n"
                + SchemaWriter.body(schema, db) + "\n";
    }

    /** A later one: its name, and the changes this database takes. */
    static String changeName(String version, List<SchemaDiff.Change> changes) {
        return "V" + version + "__" + SchemaDiff.summary(changes) + ".sql";
    }

    static String changeText(String name, List<SchemaDiff.Change> changes, Schema schema, Database db) {
        return SchemaDiff.render(
                changes, db, schema.oracleVersion(), "The change of " + name + "'s model since the last migration");
    }

    /** What a run's migrations leave to review, one line for each change that waits. */
    static List<String> reviews(
            List<SchemaDiff.Change> changes, java.util.Collection<Database> databases, String dir, String version) {
        List<String> out = new ArrayList<String>();
        for (SchemaDiff.Change c : changes) {
            if (!c.safe) {
                out.add(String.format("[elcore3] ddl: REVIEW %s/*/V%s: %s", dir, version, c.description));
                continue;
            }
            // Waiting on some databases only (SQL Server's drop-and-make-again of a name taken over).
            for (Database db : databases) {
                if (!c.safeOn(db)) {
                    out.add(String.format("[elcore3] ddl: REVIEW %s/%s/V%s: %s", dir, db.id, version, c.description));
                }
            }
        }
        return out;
    }

    /** -PddlBaseline: the state starts from the model over a Flyway history the project wrote itself. */
    static final String BASELINE = "elasticore.ddl.baseline";

    private static boolean baseline() {
        String asked = System.getProperty(BASELINE);
        return asked != null && !"false".equals(asked);
    }

    /** The state, whole or not at all: written beside, then moved over the old one. */
    private void writeState(File stateFile, Schema schema, Group g) throws IOException {
        schema.databases().clear();
        for (Database db : g.databases) schema.databases().add(db.id);
        if (dry != null) {
            dry.accept(stateFile, schema.toJson());
            System.out.println("    migration    " + relative(stateFile) + "  WROTE");
            return;
        }
        Files.createDirectories(stateFile.getParentFile().toPath());
        File tmp = new File(stateFile.getParentFile(), stateFile.getName() + ".tmp");
        Files.write(tmp.toPath(), schema.toJson().getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(tmp.toPath(), stateFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp.toPath(), stateFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        System.out.println("    migration    " + relative(stateFile) + "  WROTE");
    }

    /** Refusals: a history this run would break. The runner fails the model check with them. */
    private final List<String> problems = new ArrayList<String>();

    List<String> problems() {
        return problems;
    }

    private static boolean hasMigrations(File vendorDir) {
        String[] names = vendorDir.list();
        if (names == null) return false;
        for (String n : names) if (n.startsWith("V") && n.endsWith(".sql")) return true;
        return false;
    }

    /**
     * -PddlBaseline: the state starts from the model over a history of the project's own, and
     * takes its keys' and indexes' names over - the database may call them otherwise (SchemaDiff
     * waits on them). Both places a history can be: migration/{db}/ and migration/ itself.
     */
    private void startFromTheModel(File stateFile, Schema schema, Group g) throws IOException {
        // From these databases' histories: one added later starts from the model, by its names.
        schema.takeOverKeysAndIndexes(idSet(g.databases));
        String before = MigrationSquash.stateHash(stateFile);
        writeState(stateFile, schema, g);
        if (dry == null) {
            MigrationSquash.record(
                    new File(projectRoot), stateFile, before, java.util.Collections.<File, String>emptyMap());
        }
    }

    /**
     * Whether migration/ itself holds a Flyway history of the project's own - a migration Flyway
     * reads (versioned V, undo U, repeatable R, baseline B) straight in it, the sign that Spring
     * Boot's default location, which takes the folders under it too, is in use. A folder of its own
     * under migration/ (Flyway's "common" beside "{vendor}") is read only where the project's
     * locations name it, so it is not counted.
     */
    static boolean hasOwnHistory(File dir) {
        return ownHistoryFile(dir) != null;
    }

    /** The first such migration's name, or null. */
    static String ownHistoryFile(File dir) {
        String[] names = dir.list();
        if (names == null) return null;
        java.util.Arrays.sort(names);
        for (String n : names) {
            if (new File(dir, n).isFile()
                    && n.endsWith(".sql")
                    && n.length() > 1
                    && "VURB".indexOf(n.charAt(0)) >= 0
                    && n.indexOf("__") > 0) {
                return n;
            }
        }
        return null;
    }

    private static Set<String> idSet(Set<Database> dbs) {
        Set<String> out = new LinkedHashSet<String>();
        for (Database d : dbs) out.add(d.id);
        return out;
    }

    /** The state of the migrations of a schema: the project's ("db") or a separate domain's ("db/{domain}"). */
    static File stateFile(String root, String dir) {
        return new File(root, "src/main/resources/" + dir + "/migration/schema-state.json");
    }

    private String relative(File f) {
        String p = f.getAbsolutePath().replace('\\', '/');
        String r = new File(projectRoot).getAbsolutePath().replace('\\', '/');
        return p.startsWith(r) ? p.substring(r.length() + 1) : p;
    }

    /**
     * The migration's version: the time it was written (elasticore.ddl.now, for a test, says it), or the second after
     * the last one there. The clocks differ - Korea's is nine hours before a build server's in UTC - and Flyway stops
     * at a version below one a database has run.
     */
    private static String versionAfter(List<File> histories) throws IOException {
        String fixed = System.getProperty("elasticore.ddl.now");
        if (fixed != null && !fixed.trim().isEmpty()) return fixed.trim();
        long version = Long.parseLong(
                LocalDateTime.now(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
        for (File dir : histories) {
            if (!dir.isDirectory()) continue;
            try (java.util.stream.Stream<java.nio.file.Path> all = Files.walk(dir.toPath(), 2)) {
                for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) all::iterator) {
                    java.util.regex.Matcher m =
                            WRITTEN_AT.matcher(p.getFileName().toString());
                    if (m.matches()) version = Math.max(version, Long.parseLong(m.group(1)) + 1);
                }
            }
        }
        return String.valueOf(version);
    }

    private static final java.util.regex.Pattern WRITTEN_AT = java.util.regex.Pattern.compile("V(\\d{14})__.*\\.sql");

    private static String ids(Set<Database> dbs) {
        List<String> out = new ArrayList<String>();
        for (Database d : dbs) out.add(d.id);
        return String.join(", ", out);
    }
}
