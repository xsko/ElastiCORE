package io.elasticore.base.model.pub.ossie;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.ModelDomain;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.entity.BaseFieldType;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.EntityModels;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.enums.EnumConstant;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.loader.DslLocations;
import io.elasticore.base.model.pub.rules.ClassLines;
import io.elasticore.base.model.pub.rules.EntityTable;
import io.elasticore.base.model.pub.rules.EnumLabelColumns;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.ValuePart;
import io.elasticore.base.model.pub.rules.base.FieldAccess;
import io.elasticore.base.model.pub.rules.base.JsonViews;
import io.elasticore.base.model.pub.rules.naming.PhysicalNames;
import io.elasticore.base.util.ConsoleLog;
import io.elasticore.base.util.FileWrites;
import io.elasticore.base.util.StringUtils;
import io.elasticore.base.util.YamlText;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The model, written down as an Apache Ossie semantic model.
 *
 * Ossie (incubating) is the ASF's vendor-neutral format for exchanging
 * semantic metadata - datasets, fields, relationships, metrics - across
 * analytics, BI and AI platforms. An ElastiCORE blueprint already states what
 * the dataset side of that spec asks for: entities with tables, typed fields,
 * keys and declared relations. This walker says it in Ossie's words, so a
 * domain generated here is consumable by the tools that read them, without
 * anyone re-declaring the model in a second file that then drifts.
 *
 * Written to the core spec 0.3.0.dev0 (core-spec/spec.md): one model per
 * document, flat at the root; every field an expression; each value type one
 * of the spec's DataTypes. One document for the whole project, so the
 * relationships that cross domain files stay inside one model. Expressions
 * are the top-level sql, the portable form in OSSIE_SQL_2026, the one dialect
 * the spec gives a meaning; a @formula the Ossie language cannot say keeps its
 * SQL as an ANSI_SQL dialect entry, which a consumer may ignore (OssieSql).
 *
 * Only what the blueprint actually knows is emitted:
 * - columns as the generated entities map them - an enum by its column, an
 *   embedded value by each of its columns, a reference by its join column;
 * - no password and no write-only column: the DSL says those are never read
 *   back, and a semantic layer is a reader; nor a column marked @sensitive,
 *   which the application reads but a tool writing queries is not to be offered;
 * - an enumeration's codes and labels, as the field's ai_context, since the
 *   table holds the code and only the DSL says what PLC means - with the
 *   label in each language its label_en columns give;
 * - what Ossie has no word for (a lifecycle, who may read a row, a value the
 *   model derives) as an ELASTICORE nonportable extension;
 * - the business's own words (@terms) as synonyms, and its measures
 *   (metrics:) as Ossie metrics, one over one entity in that entity's
 *   dataset - only those the DSL declares. A metric invented from entity
 *   fields would be exporting a guess.
 *
 * The export is opt-in - a project asks for it by naming the ossie-export
 * rule set - and a failure degrades the export, never the build.
 */
public final class OssieSemanticModelExporter {

    public static final String FILE_NAME = "semantic_model.yml";

    /** The rule-set name a project opts in with. */
    public static final String RULE_SET = "ossie-export";

    /** The core spec version this writes. */
    public static final String SPEC_VERSION = "0.3.0.dev0";

    /** The vendor name of what Ossie has no word for. */
    public static final String VENDOR = "ELASTICORE";

    /**
     * The system property a project names its model with - the plugin's
     * {@code elasticore { ossieName = '...' }} sets it. Unset, the model is
     * named after its domains, as it always was.
     */
    public static final String NAME_PROPERTY = "elasticore.ossie.name";

    private final StringBuilder out = new StringBuilder();
    private final List<String> relationships = new ArrayList<String>();
    private final Map<Entity, String> datasetNames = new IdentityHashMap<Entity, String>();
    /** The columns each dataset leaves out, with what does: a metric reads none of them. */
    private final IdentityHashMap<Entity, Map<String, String>> leftOutOf =
            new IdentityHashMap<Entity, Map<String, String>>();
    /** The fields of a JOINED subclass whose columns are in a table above its own, with the entity it extends. */
    private final IdentityHashMap<Entity, Map<String, Entity>> inParentsTable =
            new IdentityHashMap<Entity, Map<String, Entity>>();
    /** The datasets whose rows a filter limits: a metric over one says so. */
    private final Set<String> filtered = new HashSet<String>();
    /** Whether a column was left out for @sensitive: the model's instructions then say so. */
    private boolean anySensitive;
    /** The fields whose @sensitive was already said to be ignored. */
    private final Set<Field> warned = java.util.Collections.newSetFromMap(new IdentityHashMap<Field, Boolean>());

    /** The tables in the order of the model, each with the model it is of. */
    private final Map<Entity, ECoreModel> models = new LinkedHashMap<Entity, ECoreModel>();
    /** The key each dataset is exported with; empty for one that has none. */
    private final IdentityHashMap<Entity, List<String>> primaryKeys = new IdentityHashMap<Entity, List<String>>();

    private final List<String> domains = new ArrayList<String>();
    /** Every loaded domain, also one with no table of its own: its metrics: are still read. */
    private final List<Unit> domainUnits = new ArrayList<Unit>();
    private ECoreModelContext ctx;
    /** The model of the entity being exported. */
    private ECoreModel model;

    /** What the export says of the model, in its order: printed with the file, counted by elcoreValidate. */
    private final List<String> warnings = new ArrayList<String>();
    /** What the export leaves out because the model asks for it: said, and never counted - there is nothing to correct. */
    private final List<String> notes = new ArrayList<String>();

    /** Whether the domain being read keeps an enumeration without a code by its name: JPA alone has an ordinal. */
    private boolean byName;

    private void read(Unit u) {
        ctx = u.ctx;
        model = u.model;
        byName = RulesConfig.persistenceOfMode(u.model.getConfig("mode", "jpa")) != RulesConfig.Persistence.JPA;
    }

    /** Whether the document is of the 3.0 code, whose classes have the lines ClassLines says; else of 2.x's. */
    private final boolean threeZero;

    private OssieSemanticModelExporter(boolean threeZero) {
        this.threeZero = threeZero;
    }

    private void warn(String message) {
        warnings.add(message);
    }

    /**
     * Whether any loaded domain, or the project, asked for the export.
     *
     * The rule set itself generates nothing - it is the opt-in signal this
     * reads, from the same keys every other rule selection uses.
     */
    public static boolean requested(List<ECoreModel> models) {
        return requested(models, false);
    }

    /**
     * As above, for a run of a Kotlin build or not: the domain's list is the
     * one that run takes - publisher.rules.kt in a Kotlin build, else the
     * publisher.rules list. A publisher.rules map is never read as a list
     * (RulesConfig.domainList).
     */
    public static boolean requested(List<ECoreModel> models, boolean kotlin) {
        String property = System.getProperty("elasticore.publisher.rules");
        if (property != null && property.contains(RULE_SET)) return true;
        // The build's rules list (elasticore { rules = ['ossie-export'] }).
        if (io.elasticore.base.model.pub.rules.RulesConfig.addedRules().contains(RULE_SET)) return true;

        if (models == null) return false;
        for (ECoreModel model : models) {
            List<String> declared = kotlin
                    ? io.elasticore.base.model.pub.rules.RulesConfig.domainList(model, "publisher.rules.kt")
                    : null;
            if (declared == null) {
                declared = io.elasticore.base.model.pub.rules.RulesConfig.domainList(model, "publisher.rules");
            }
            if (declared != null && declared.contains(RULE_SET)) return true;
        }
        return false;
    }

    /** Writes {@code semantic_model.yml} of the code 2.x generates into the blueprint root. */
    public static void export(List<ECoreModelContext> contexts, String blueprintRootPath) {
        export(contexts, blueprintRootPath, false);
    }

    /** As export, of the 3.0 code or of 2.x's. */
    public static void export(List<ECoreModelContext> contexts, String blueprintRootPath, boolean threeZero) {
        OssieSemanticModelExporter exporter = new OssieSemanticModelExporter(threeZero);
        try {
            exporter.build(contexts);
            exporter.write(new File(blueprintRootPath, FILE_NAME));
            exporter.printWarnings();
            ConsoleLog.printInfo("[ossie] semantic model exported: "
                    + blueprintRootPath + "/" + FILE_NAME);
        } catch (Exception e) {
            exporter.warn("[ossie] semantic model export failed: " + e);
            exporter.printWarnings();
        }
    }

    private void printWarnings() {
        for (String warning : warnings) ConsoleLog.printDslWarn(warning);
        for (String note : notes) ConsoleLog.printNote(DslLocations.located(note));
    }

    /**
     * What export would write, without writing it; null when it would fail.
     *
     * @param warnings takes what the export says of the model
     * @param notes takes what it leaves out because the model asks for it (@sensitive, @writeonly ...)
     */
    public static String preview(
            List<ECoreModelContext> contexts, boolean threeZero, List<String> warnings, List<String> notes) {
        OssieSemanticModelExporter exporter = new OssieSemanticModelExporter(threeZero);
        String text = null;
        try {
            exporter.build(contexts);
            text = exporter.out.toString();
        } catch (RuntimeException e) {
            exporter.warn("[ossie] semantic model export failed: " + e);
        }
        warnings.addAll(exporter.warnings);
        for (String note : exporter.notes) notes.add(DslLocations.located(note));
        return text;
    }

    /** The whole document, as text: for a test that reads it without a file. */
    static String render(List<ECoreModelContext> contexts) {
        OssieSemanticModelExporter exporter = new OssieSemanticModelExporter(false);
        exporter.build(contexts);
        return exporter.out.toString();
    }

    // ---- the document --------------------------------------------------------

    private static final class Unit {
        final ECoreModelContext ctx;
        final String domain;
        final ECoreModel model;
        final Entity entity;

        Unit(ECoreModelContext ctx, String domain, ECoreModel model, Entity entity) {
            this.ctx = ctx;
            this.domain = domain;
            this.model = model;
            this.entity = entity;
        }
    }

    private void build(List<ECoreModelContext> contexts) {
        // Every table of every domain first: a dataset's name is unique in the
        // model, so a name two domains share is qualified with its domain.
        List<Unit> units = new ArrayList<Unit>();
        Map<String, Integer> seen = new LinkedHashMap<String, Integer>();
        for (ECoreModelContext c : contexts) {
            String[] names = c.getInternalDomainNames();
            if (names == null) continue;
            for (String domainName : names) {
                ModelDomain domain = c.getDomain(domainName);
                if (domain == null || domain.getModel() == null) continue;
                domainUnits.add(new Unit(c, domainName, domain.getModel(), null));
                EntityModels entities = domain.getModel().getEntityModels();
                if (entities == null) continue;
                if (!domains.contains(domainName)) domains.add(domainName);
                ModelComponentItems<Entity> items = entities.getItems();
                for (int i = 0; i < items.size(); i++) {
                    Entity entity = items.get(i);
                    if (entity == null || !isTable(entity)) continue;
                    units.add(new Unit(c, domainName, domain.getModel(), entity));
                    String name = entity.getIdentity().getName();
                    seen.put(name, seen.containsKey(name) ? seen.get(name) + 1 : 1);
                }
            }
        }
        for (Unit u : units) {
            String name = u.entity.getIdentity().getName();
            datasetNames.put(u.entity, seen.get(name) > 1 ? u.domain + "_" + name : name);
            models.put(u.entity, u.model);
        }

        // The datasets first, into their own text: the instructions say whether any column was marked @sensitive.
        List<Written> written = new ArrayList<Written>();
        for (Unit u : units) {
            read(u);
            written.add(dataset(u));
        }

        out.append("# Apache Ossie (incubating) semantic model - core spec ").append(SPEC_VERSION).append('\n');
        out.append("# Generated by ElastiCORE from the blueprint DSL - do not edit;\n");
        out.append("# regenerate with the ossie-export rule set.\n");
        out.append("version: ").append(SPEC_VERSION).append('\n');
        out.append("name: ").append(plain(modelName())).append('\n');
        out.append("description: ").append(yaml("Domain model of " + join(domains, ", ")
                + ", as its ElastiCORE DSL declares it")).append('\n');
        out.append("ai_context:\n");
        out.append("  instructions: ")
                .append(yaml("Each dataset is a table the generated application owns. "
                        + "An enumeration column holds a code; the field's ai_context lists every code and its label. "
                        + "Amounts (money) are decimals with their scale; a quantity is a count that is never negative. "
                        + "Password and write-only columns are left out on purpose. "
                        // Said only where a column was marked: a model without one is written as it always was.
                        + (anySensitive ? "So are the columns the model marks sensitive. " : "")
                        + "Lifecycles, access rules and derived values are in the ELASTICORE nonportable extensions."))
                .append('\n');
        out.append("datasets:\n");
        // The metrics are read once every dataset is: one of a dataset goes in it, beside its fields.
        Map<String, List<String>> ofDataset = new LinkedHashMap<String, List<String>>();
        List<String> ofModel = new ArrayList<String>();
        metrics(written, ofDataset, ofModel);
        for (Written w : written) {
            out.append(w.head);
            List<String> own = ofDataset.get(w.name);
            if (own != null) {
                out.append("    metrics:\n");
                for (String m : own) out.append(m);
            }
            out.append(w.tail);
        }
        if (!relationships.isEmpty()) {
            out.append("relationships:\n");
            for (String r : relationships) out.append(r);
        }
        if (!ofModel.isEmpty()) {
            out.append("metrics:\n");
            for (String m : ofModel) out.append(m);
        }
        Map<String, Object> ext = new LinkedHashMap<String, Object>();
        ext.put("generator", "ElastiCORE");
        ext.put("domains", domains);
        customExtension("", ext);
    }

    /**
     * The model's name: the one the project gave it, or else its domains
     * joined. Joined, a project of nine domains is named by a sentence; the
     * name is how a BI or AI tool lists the model, so a project may say it.
     * Either way it is written as an identifier, and a given name that had to
     * change to be one is said.
     */
    private String modelName() {
        String given = System.getProperty(NAME_PROPERTY);
        if (given == null || given.trim().isEmpty()) return identifier(join(domains, "_"));
        String name = identifier(given.trim());
        if (!name.equals(given.trim())) {
            warn("[ossie] model name '" + given.trim() + "' is written as " + name + " - letters, digits and _ only.");
        }
        return name;
    }

    /** An entity with a table of its own: not an abstract parent, not a value embedded in another's. */
    private static boolean isTable(Entity entity) {
        return !entity.getMetaInfo().hasMetaAnnotation("abstract")
                && !entity.getMetaInfo().hasMetaAnnotation("embeddable");
    }

    // ---- a dataset ---------------------------------------------------------------

    /** A dataset as written, up to where its metrics go and from there, and the names of its fields. */
    private static final class Written {
        final String name;
        final String head;
        final List<String> fields;
        final String tail;

        Written(String name, String head, List<String> fields, String tail) {
            this.name = name;
            this.head = head;
            this.fields = fields;
            this.tail = tail;
        }
    }

    private Written dataset(Unit u) {
        Entity entity = u.entity;
        String name = datasetNames.get(entity);
        StringBuilder b = new StringBuilder();

        b.append("  - name: ").append(plain(name)).append('\n');
        // Its own table, or the one it shares with the entity its hierarchy starts with.
        Entity holder = EntityTable.of(entity, model, ctx);
        b.append("    source: ")
                .append(plain(table(holder, models.containsKey(holder) ? models.get(holder) : model)))
                .append('\n');

        List<Field> all = inItsTable(
                entity, new ArrayList<Field>(entity.getAllFieldListMap().values()));
        Map<String, String> leftOut = leftOutColumns(entity, all);
        leftOutOf.put(entity, leftOut);
        List<String> omitted = new ArrayList<String>(leftOut.keySet());
        if (leftOut.containsValue(SENSITIVE)) anySensitive = true;
        List<String> pk = keyColumns(entity, all);
        List<List<String>> primary = withoutLeftOut(entity, "primary", Collections.singletonList(pk), omitted);
        if (primary.isEmpty()) pk.clear();
        primaryKeys.put(entity, pk);
        if (!pk.isEmpty())
            b.append("    primary_key: [").append(join(plain(pk), ", ")).append("]\n");

        // The unique keys come here, once the fields below have said which references are one to one.
        int uniqueAt = b.length();

        String label = entity.getMetaInfo().getMetaAnnotationValue("label");
        String description = label != null && !label.trim().isEmpty() ? label.trim() : null;
        // What the model says about the entity beside its label: desc:, or the text after " | " (issue 569).
        String described = entity.getMetaInfo().describedAs();
        if (described != null) description = description == null ? described : description + " - " + described;
        String filter = and(holder.equals(entity) ? null : rowsOf(entity, holder), rowFilter(entity, pk));
        if (filter != null) {
            filtered.add(name);
            description = (description == null ? "" : description + " ") + "(rows only where: " + filter + ")";
        }
        List<String> apart = inTablesOfTheirOwn(entity);
        if (!apart.isEmpty()) {
            description = (description == null ? "" : description + " ") + "(without the rows of " + join(apart, ", ")
                    + ", each in a table of its own)";
        }
        if (description != null)
            b.append("    description: ").append(yaml(description)).append('\n');
        List<String> terms = withTranslations(
                termsOf(entity.getMetaInfo().getMetaAnnotationValue("terms")),
                entity.getMetaInfo().getMetaAnnotationMap() == null
                        ? null
                        : entity.getMetaInfo().getMetaAnnotationMap().get("label"));
        if (!terms.isEmpty())
            b.append("    ai_context:\n      synonyms: ").append(list(terms)).append('\n');

        // The fields, keyed by column: a column is in a table once.
        Map<String, String> fields = new LinkedHashMap<String, String>();
        List<List<String>> oneToOnes = new ArrayList<List<String>>();
        integerColumns = integerColumnsOf(all);
        for (Field f : all) {
            if (f.hasAnnotation("sensitive")) warnOfSensitive(entity, f);
            if (f.getTypeInfo().isList() || f.hasAnnotation("transient")) continue;
            EnumModel en = enumOf(f);
            Entity target = en == null ? entityOf(f) : null;
            if (f.getTypeInfo().isBaseType() || en != null) {
                if (leftOutBy(columnOf(f), leftOut) == null)
                    field(
                            fields,
                            io.elasticore.base.model.pub.rules.verify.SpecFactory.asState(entity, f, model),
                            columnOf(f),
                            null,
                            en);
            } else if (target != null && target.getMetaInfo().hasMetaAnnotation("embeddable")) {
                embedded(fields, f, target, leftOut);
            } else if (target != null && isTable(target) && !leftOut(f)) {
                List<String> join = reference(fields, entity, f, target, all, leftOut);
                if (join != null) oneToOnes.add(join);
            }
        }
        List<List<String>> declared = uniqueKeys(entity, all);
        for (List<String> join : oneToOnes) if (!holdsAKey(join, pk, declared)) declared.add(join);
        List<List<String>> unique = withoutLeftOut(entity, "unique", declared, omitted);
        if (!unique.isEmpty()) {
            StringBuilder keys = new StringBuilder("    unique_keys:\n");
            for (List<String> key : unique)
                keys.append("      - [").append(join(plain(key), ", ")).append("]\n");
            b.insert(uniqueAt, keys);
        }
        b.append("    fields:\n");
        for (String text : fields.values()) b.append(text);

        Map<String, Object> ext = new LinkedHashMap<String, Object>();
        ext.put("entity", entity.getIdentity().getName());
        ext.put("domain", u.domain);
        if (filter != null) ext.put("row_filter", filter);
        String owner = entity.getMetaInfo().getMetaAnnotationValue("owner");
        if (owner != null) ext.put("owner", owner);
        Map<String, String> access = keyValues(entity.getMetaInfo().getMetaAnnotation("access"));
        if (!access.isEmpty()) {
            // An entry that joins words (owner | MANAGER) is exported as the runtime reads it: owner|MANAGER.
            for (Map.Entry<String, String> en : access.entrySet()) {
                String value = en.getValue();
                if (value == null || (value.indexOf('|') < 0 && value.indexOf('&') < 0)) continue;
                io.elasticore.base.model.pub.rules.base.AccessExpression read =
                        io.elasticore.base.model.pub.rules.base.AccessExpression.parse(value);
                if (read != null) en.setValue(read.text());
            }
            access.put("*", access.containsKey("*") ? access.get("*") : "admin");
            ext.put("access", access);
        }
        if (entity.getStates() != null && !entity.getStates().isEmpty()) ext.put("states", entity.getStates());
        String events = entity.getMetaInfo().getMetaAnnotationValue("event");
        if (events != null) ext.put("events", events);
        if (!omitted.isEmpty()) ext.put("omitted_columns", omitted);
        return new Written(name, b.toString(), new ArrayList<String>(fields.keySet()), extension("    ", ext));
    }

    /** Hibernate's Where or SQLRestriction as the class says it, fully qualified or not, and its arguments. */
    private static final Pattern ROW_FILTER = Pattern.compile(
            "@(?:org\\.hibernate\\.annotations\\.)?(Where|SQLRestriction)\\s*\\((.*)\\)", Pattern.DOTALL);

    /** One string literal, named clause or value or not named: the SQL is in it. */
    private static final Pattern LITERAL =
            Pattern.compile("\\s*(?:(?:clause|value)\\s*=\\s*)?\"((?:[^\"\\\\]|\\\\.)*)\"\\s*", Pattern.DOTALL);

    /**
     * The rows of the table the application reads, as the entity's class says:
     * the Hibernate SQLRestriction or Where the DSL hands to it, as in
     * {@code @jpa:Where(clause = "delete_yn = 'N'")}. Read as Hibernate reads
     * it: in a hierarchy the filter of the entity it starts with holds for every
     * entity of it, and one that extends it has none of its own - under each
     * strategy, from Hibernate 6.4 to 7. Null when there is none. What is not
     * exported is said.
     *
     * @param key the key the dataset is exported with
     */
    private String rowFilter(Entity entity, List<String> key) {
        String mode = model.getConfig("mode", "jpa");
        boolean jpa = !RulesConfig.mybatis(mode) && !RulesConfig.mongo(mode);
        Entity root = EntityTable.root(entity, model, ctx);
        String self = entity.getIdentity().getName();
        String clause;
        if (threeZero) {
            // The line the generated class has; what of the model's does not hold the build has said (ClassLines).
            String line = jpa
                    ? ClassLines.of(root, EntityTable.above(root, model, ctx)).filter()
                    : null;
            clause = line == null ? null : clauseOf(Collections.singletonList(line), root, entity);
        } else if (!jpa) {
            warnOfFilterNoStatementHas(entity, RulesConfig.mybatis(mode) ? "MyBatis" : "MongoDB");
            return null;
        } else {
            warnOfParentFilter(entity);
            if (!root.equals(entity)) {
                for (Matcher a : rowFilters(ClassLines.declared(entity))) {
                    warn("[ossie] " + self + ": @" + a.group(1) + "(" + a.group(2)
                            + ") is not exported - Hibernate takes"
                            + " the row filter of a hierarchy from the entity it starts with, "
                            + root.getIdentity().getName() + ", and reads none on " + self + ".");
                }
            }
            clause = clauseOf(ClassLines.declared(root), root, entity);
        }
        if (root.equals(entity)) return clause;
        if (clause == null || !"JOINED".equals(EntityTable.strategy(root))) return clause;
        // The columns the clause names are in the table of the entity above, which this dataset is not over.
        String above = table(root, models.containsKey(root) ? models.get(root) : model);
        if (key.isEmpty()) {
            warn("[ossie] " + self + ": the row filter of "
                    + root.getIdentity().getName() + ", " + clause + ", reads the table " + above
                    + ", and without " + self + "'s key nothing joins the two - it is left out of the dataset.");
            return null;
        }
        List<String> columns = new ArrayList<String>();
        for (String column : key) columns.add(OssieSql.column(column));
        String joined = join(columns, ", ");
        return (columns.size() == 1 ? joined : "(" + joined + ")") + " IN (SELECT " + joined + " FROM "
                + OssieSql.table(above) + " WHERE " + clause + ")";
    }

    /** The clause among the lines of an entity's class, SQLRestriction over Where; none, and said, where it is no literal. */
    private String clauseOf(List<String> lines, Entity entity, Entity dataset) {
        Map<String, String> clauses = new TreeMap<String, String>();
        for (Matcher a : rowFilters(lines)) {
            Matcher literal = LITERAL.matcher(a.group(2));
            if (!literal.matches()) {
                String of = entity.equals(dataset)
                        ? ""
                        : " of " + entity.getIdentity().getName();
                warn("[ossie] " + dataset.getIdentity().getName() + ": @" + a.group(1) + "(" + a.group(2) + ")" + of
                        + " is not one string literal - its row filter is left out of the dataset.");
                continue;
            }
            // The SQL the literal holds: a quote or a backslash in it is escaped in Java.
            clauses.put(a.group(1), literal.group(1).replaceAll("\\\\([\"\\\\])", "$1"));
        }
        return clauses.containsKey("SQLRestriction") ? clauses.get("SQLRestriction") : clauses.get("Where");
    }

    /** The Where and SQLRestriction annotations among the lines of a class, readable or not. */
    private static List<Matcher> rowFilters(List<String> lines) {
        List<Matcher> found = new ArrayList<Matcher>();
        for (String line : lines) {
            Matcher a = ROW_FILTER.matcher(line.trim());
            if (a.matches()) found.add(a);
        }
        return found;
    }

    /**
     * Hibernate reads the filter of a plain abstract parent only when the parent
     * is an entity, and the code generated from this model decides that: 2.x
     * writes one with a key or a discriminator as an entity, and anything
     * else as a MappedSuperclass, whose filter filters nothing. The export does
     * not guess; it says so.
     */
    private void warnOfParentFilter(Entity entity) {
        for (Entity parent : EntityTable.above(entity, model, ctx)) {
            if (!EntityTable.isFrame(parent)
                    || rowFilters(ClassLines.declared(parent)).isEmpty()) continue;
            String self = entity.getIdentity().getName();
            String of = parent.getIdentity().getName();
            warn("[ossie] " + self + ": its parent " + of + " has a row filter on its class,"
                    + " which Hibernate applies to " + self + " only if " + of + " is written as an entity,"
                    + " not as a MappedSuperclass - it is not exported for " + self + ".");
            return;
        }
    }

    /** Over MyBatis and MongoDB no statement has Hibernate's filter: the rows it hides are read. */
    private void warnOfFilterNoStatementHas(Entity entity, String store) {
        List<Entity> all = new ArrayList<Entity>(Collections.singletonList(entity));
        all.addAll(EntityTable.above(entity, model, ctx));
        for (Entity at : all) {
            if (rowFilters(ClassLines.declared(at)).isEmpty()) continue;
            String of =
                    at.equals(entity) ? "" : " its parent " + at.getIdentity().getName() + " has";
            warn("[ossie] " + entity.getIdentity().getName() + ": the row filter" + of + " on its class is"
                    + " Hibernate's, and the code over " + store + " reads every row - it is not exported.");
            return;
        }
    }

    /**
     * The fields whose columns are in the entity's own table. Under JOINED a subclass's table
     * holds the key and what it declares, with any plain @abstract frame between it and the
     * entity it extends; the other columns are in the tables above it. Elsewhere, all of them.
     */
    private List<Field> inItsTable(Entity entity, List<Field> all) {
        // What each entity of the chain declares is in its table, with the frames between it and the next.
        Map<String, Entity> tableOf = new LinkedHashMap<String, Entity>();
        Entity holder = entity;
        Entity above = null;
        List<Entity> chain = new ArrayList<Entity>(Collections.singletonList(entity));
        chain.addAll(EntityTable.above(entity, model, ctx));
        for (Entity at : chain) {
            if (!at.equals(entity) && !EntityTable.isFrame(at)) {
                holder = at;
                if (above == null) above = at;
            }
            ModelComponentItems<Field> items = at.getItems();
            for (int i = 0; items != null && i < items.size(); i++) {
                String name = items.get(i).getName();
                if (!tableOf.containsKey(name)) tableOf.put(name, holder);
            }
        }
        // JOINED is said by the topmost entity of the hierarchy (@jpa:Inheritance).
        if (above == null || !"JOINED".equals(EntityTable.strategy(EntityTable.root(above, model, ctx)))) return all;
        List<Field> out = new ArrayList<Field>();
        Map<String, Entity> elsewhere = new LinkedHashMap<String, Entity>();
        for (Field f : all) {
            Entity in = tableOf.get(f.getName());
            if (entity.equals(in) || isKey(f)) out.add(f);
            else elsewhere.put(f.getName(), in == null ? above : in);
        }
        inParentsTable.put(entity, elsewhere);
        return out;
    }

    /** Under TABLE_PER_CLASS, the entities that extend this one: the application reads theirs as its rows too. */
    private List<String> inTablesOfTheirOwn(Entity entity) {
        List<String> found = new ArrayList<String>();
        if (!"TABLE_PER_CLASS".equals(EntityTable.strategy(EntityTable.root(entity, model, ctx)))) return found;
        for (Entity other : models.keySet()) {
            if (EntityTable.above(other, model, ctx).contains(entity)) found.add(datasetNames.get(other));
        }
        return found;
    }

    /** The conditions both, or the one there is. */
    private static String and(String first, String second) {
        return first == null ? second : second == null ? first : first + " AND (" + second + ")";
    }

    /** The name of a discriminator column, and its value, in an annotation of JPA the DSL hands to the class. */
    private static final Pattern DISCRIMINATOR_COLUMN =
            Pattern.compile("DiscriminatorColumn\\s*\\((.*)\\)", Pattern.DOTALL);

    private static final Pattern DISCRIMINATOR_VALUE =
            Pattern.compile("DiscriminatorValue\\s*\\(\\s*(?:value\\s*=\\s*)?\"([^\"]*)\"\\s*\\)");

    /**
     * Which rows of the table of the entity its hierarchy starts with are the entity's: those with its discriminator
     * value, or with that of an entity that extends it. As the JPA code writes both: the column of a @discriminator
     * field or a @jpa:DiscriminatorColumn, else dtype; the value of @rollup or @jpa:DiscriminatorValue, else the
     * entity's name.
     * Null, and said, where the column is not named by a text, or a number is wanted and the value is none.
     */
    private String rowsOf(Entity entity, Entity root) {
        String column = "dtype";
        boolean number = false;
        // Its own, or that of an @abstract class above it, as the JPA class has it.
        for (Field f : new ArrayList<Field>(root.getAllFieldListMap().values())) {
            if (!f.hasAnnotation("discriminator")) continue;
            column = columnOf(f);
            number = "Integer".equals(ossieType(f));
        }
        String declared = nativeAnnotation(root, DISCRIMINATOR_COLUMN);
        if (declared != null) {
            Matcher name = Pattern.compile("name\\s*=\\s*\"([^\"]+)\"").matcher(declared);
            if (name.find()) column = StringUtils.camelToSnake(name.group(1));
            else if (declared.contains("name")) column = null;
            number = declared.contains("INTEGER");
        }
        List<String> values = new ArrayList<String>();
        if (column != null) values.add(discriminatorValue(entity, number));
        for (Entity other : models.keySet()) {
            if (EntityTable.above(other, model, ctx).contains(entity)) values.add(discriminatorValue(other, number));
        }
        if (column == null || values.contains(null)) {
            warn("[ossie] " + entity.getIdentity().getName() + ": its rows are in the table of "
                    + root.getIdentity().getName() + ", and which of them they are cannot be said"
                    + " (its discriminator) - the dataset has every row of that table.");
            return null;
        }
        return values.size() == 1 ? column + " = " + values.get(0) : column + " IN (" + join(values, ", ") + ")";
    }

    /** The value the rows of the entity have in the discriminator column, as SQL writes it; null when it has none. */
    private static String discriminatorValue(Entity entity, boolean number) {
        String value;
        if (entity.getMetaInfo().hasMetaAnnotation("rollup")) {
            value = entity.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_ROLL_UP_DISCRIMINATOR);
            if (value == null)
                value = entity.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_ROLL_UP_TARGET);
        } else {
            value = nativeAnnotation(entity, DISCRIMINATOR_VALUE);
        }
        value = unquote(value);
        if (value == null || value.trim().isEmpty())
            value = entity.getIdentity().getName();
        value = value.trim();
        if (number) return value.matches("-?\\d+") ? value : null;
        return "'" + value.replace("'", "''") + "'";
    }

    /** What the pattern finds in an annotation of JPA the entity's class is given (@jpa:...), or null. */
    private static String nativeAnnotation(Entity entity, Pattern annotation) {
        Map<String, Annotation> meta = entity.getMetaInfo().getMetaAnnotationMap();
        if (meta == null) return null;
        for (Map.Entry<String, Annotation> e : meta.entrySet()) {
            if (!e.getKey().contains("jpa:") && !e.getKey().contains("entity:")) continue;
            Matcher m = annotation.matcher(String.valueOf(e.getValue()));
            if (m.find()) return m.group(1);
        }
        return null;
    }

    private String table(Entity entity, ECoreModel model) {
        // The prefix comes before the @table name too - the same answer the
        // generated @Table annotation gives (2.x and 3.0).
        String declared = entity.getMetaInfo().getMetaAnnotationValue("table");
        String prefix = model.getConfig("table.prefix");
        String table = (prefix != null && !prefix.isEmpty() ? prefix : "")
                + (declared != null ? declared : entity.getTableName());
        // Entity @schema wins over the env.yml tableSchema config.
        String schema = entity.getMetaInfo().getMetaAnnotationValue("schema");
        if (schema == null || schema.isEmpty()) {
            schema = model.getConfig("tableSchema");
        }
        if (schema == null || schema.isEmpty()) return table;
        // A dotted source cannot hold a part that has a dot itself; such a
        // name keeps the table alone, as before.
        if (schema.contains(".") || table.contains(".")) return table;
        return schema + "." + table;
    }

    private static boolean isKey(Field f) {
        return f.isPrimaryKey() || f.hasAnnotation("id") || f.hasAnnotation("pk");
    }

    /**
     * The columns of the entity's key, the whole of it: of a value its column, of an embedded value each of its
     * columns, of a reference its join column. A part of a key is no key, so where a column cannot be named there is
     * none, and that is said.
     */
    private List<String> keyColumns(Entity entity, List<Field> all) {
        Set<String> columns = new java.util.LinkedHashSet<String>();
        for (Field f : all) {
            if (!isKey(f)) continue;
            Entity target = f.getTypeInfo().isBaseType() || enumOf(f) != null ? null : entityOf(f);
            if (target == null) {
                columns.add(columnOf(f));
            } else if (target.getMetaInfo().hasMetaAnnotation("embeddable")) {
                for (ValuePart part : partsOf(target)) columns.add(embeddedColumn(f, part));
            } else {
                List<Field> keys = joinedKeys(f, target);
                List<String> join = joinColumns(f, keys, all);
                if (referenceInKey(target) != null || keys.isEmpty() || join.size() != keys.size()) {
                    warn("[ossie] " + entity.getIdentity().getName() + ": the primary key is not"
                            + " exported - the columns of " + f.getName() + ", the key of "
                            + target.getIdentity().getName() + ", cannot be named.");
                    return new ArrayList<String>();
                }
                columns.addAll(join);
            }
        }
        return new ArrayList<String>(columns);
    }

    /** The reference that is part of the entity's key, or null: the columns of a reference to it are not its keys'. */
    private Field referenceInKey(Entity entity) {
        for (Field k : new ArrayList<Field>(entity.getAllFieldListMap().values())) {
            if (isKey(k) && !k.getTypeInfo().isBaseType() && enumOf(k) == null) return k;
        }
        return null;
    }

    /**
     * {@code @password} and {@code @writeonly} ({@code @nooutput} is the same mark) are never read back by the
     * application; a semantic layer is a reader.
     */
    private static boolean neverRead(Field f) {
        return f.hasAnnotation("password")
                || f.hasAnnotation("writeonly")
                || f.hasAnnotation("nooutput")
                // An @encrypt column holds ciphertext, its blind index a hash: a query over either answers nothing
                // true - no filter, group or count by the value - so neither is exported (Ossie has no such mark).
                || f.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.ENCRYPT)
                || f.hasAnnotation(io.elasticore.base.model.pub.rules.base.EncryptRules.INDEX_OF);
    }

    /**
     * {@code @sensitive}: the application reads the value, but a tool that writes its
     * queries from this model is not to be offered it (issue 184). A key is
     * exported all the same - the dataset's key and every relationship to it
     * stand on it - and warnOfSensitive says so.
     */
    private static boolean markedSensitive(Field f) {
        return f.hasAnnotation("sensitive") && !isKey(f);
    }

    /** Left out of the export: never read back, or marked @sensitive. */
    private static boolean leftOut(Field f) {
        return neverRead(f) || markedSensitive(f);
    }

    private static final String SENSITIVE = "@sensitive";

    /** The mark that leaves the field out, for a sentence, or null for a field that is exported. */
    private static String leftOutBy(Field f) {
        if (!leftOut(f)) return null;
        // An alias first: the loader adds @writeonly beside @nooutput, and the word written is said.
        for (String mark : new String[] {"password", "nooutput", "writeonly"}) {
            if (f.hasAnnotation(mark)) return "@" + mark;
        }
        // An @encrypt field, or the index of one.
        return neverRead(f) ? "@encrypt" : SENSITIVE;
    }

    /**
     * What leaves out a value of the entity: a mark of {@link #leftOutBy(Field)}, or one that keeps it out of every
     * answer of the API (FieldAccess: @jsonignore, a @view without read). Not asked of a reference, whose key the API
     * answers, nor of a key, which the dataset and the relationships to it stand on.
     */
    private String valueLeftOutBy(Entity holder, Field f) {
        String by = leftOutBy(f);
        if (by != null || isKey(f)) return by;
        ECoreModel its = models.containsKey(holder) ? models.get(holder) : model;
        boolean inAValue = holder.getMetaInfo().hasMetaAnnotation("embeddable");
        if (FieldAccess.shown(f, inAValue, JsonViews.of(JsonViews.mode(holder, its), f, null))) return null;
        if (f.hasAnnotation("jsonignore", "ignore")) return "@jsonignore";
        // Shown but for its views, or left out by an annotation of Jackson's the DSL hands on.
        return FieldAccess.shown(f, inAValue, null) ? "@view" : "@dto";
    }

    /**
     * The columns of the table the export leaves out, in the order of the fields, each with the mark that leaves
     * it out: a value's, every column of an embedded value, the join column of a reference that is marked or whose
     * target's key is - also where the reference has a field for its identity that nobody wrote (IdReferences).
     * Known before anything is written, so that no field, key or relationship names one of them, wherever in the
     * entity the mark stands.
     */
    private Map<String, String> leftOutColumns(Entity entity, List<Field> all) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Field f : all) {
            if (f.getTypeInfo().isList() || f.hasAnnotation("transient")) continue;
            String by = leftOutBy(f);
            Entity target = f.getTypeInfo().isBaseType() || enumOf(f) != null ? null : entityOf(f);
            if (target == null) {
                String of = by != null ? null : f.getAnnotationValue("idof");
                for (Field ref : all) if (ref.getName().equals(of)) by = joinLeftOutBy(ref);
                if (of == null) by = valueLeftOutBy(entity, f);
                if (by != null) out.putIfAbsent(columnOf(f), by);
            } else if (target.getMetaInfo().hasMetaAnnotation("embeddable")) {
                by = valueLeftOutBy(entity, f);
                for (ValuePart part : partsOf(target)) {
                    String partBy = by;
                    Entity holder = target;
                    // A mark on a value inside the value leaves out every column of that one.
                    for (Field inside : part.through) {
                        if (partBy == null) partBy = valueLeftOutBy(holder, inside);
                        holder = entityOf(inside);
                    }
                    if (partBy == null) partBy = valueLeftOutBy(holder, part.field);
                    if (partBy != null) out.putIfAbsent(embeddedColumn(f, part), partBy);
                }
            } else if (isTable(target)) {
                List<Field> keys = joinedKeys(f, target);
                by = joinLeftOutBy(f);
                if (by == null) continue;
                // Only a column of its own: one a field maps (customerId, @joinBy) is that field's to export or not.
                for (String column : joinColumns(f, keys, all)) {
                    if (!heldByAField(column, all)) out.putIfAbsent(column, by);
                }
            }
        }
        return out;
    }

    /** What leaves out the join column of a reference: its own mark, or that of the key it holds; or null. */
    private String joinLeftOutBy(Field ref) {
        String by = leftOutBy(ref);
        Entity target = entityOf(ref);
        for (Field k : joinedKeys(ref, target)) if (by == null) by = keyLeftOutBy(target, k);
        return by;
    }

    /** What leaves the target's key out, for the reference that holds its value; null for a key that is exported. */
    private static String keyLeftOutBy(Entity target, Field key) {
        String by = leftOutBy(key);
        return by == null
                ? null
                : "the " + by + " key of " + target.getIdentity().getName();
    }

    /** What leaves the column out, or null. Column names compare as the database's do, ignoring case. */
    private static String leftOutBy(String column, Map<String, String> leftOut) {
        for (Map.Entry<String, String> e : leftOut.entrySet()) {
            if (e.getKey().equalsIgnoreCase(column)) return e.getValue();
        }
        return null;
    }

    /**
     * A @sensitive the export cannot honour: on a key, or on a collection that has no column here.
     * Said once per field, under the first dataset that has it: an inherited field is in every child's.
     */
    private void warnOfSensitive(Entity entity, Field f) {
        if (!warned.add(f)) return;
        String at = entity.getIdentity().getName() + "." + f.getName();
        if (isKey(f)) {
            warn("[ossie] " + at + ": @sensitive on a key is ignored - the dataset's primary key"
                    + " and the relationships to it need the column, so it is exported.");
        } else if (f.getTypeInfo().isList()) {
            warn("[ossie] " + at + ": @sensitive on a collection is ignored - it has no column in"
                    + " this dataset; mark the fields of " + f.getTypeInfo().getBaseTypeName() + " instead.");
        }
    }

    /** @unique on a field, and @Index(..., unique="true") on the entity. */
    private List<List<String>> uniqueKeys(Entity entity, List<Field> all) {
        List<List<String>> keys = new ArrayList<List<String>>();
        for (Field f : all) {
            Entity value = f.getTypeInfo().isBaseType() || f.getTypeInfo().isList() ? null : entityOf(f);
            if (value != null && value.getMetaInfo().hasMetaAnnotation("embeddable")) {
                for (ValuePart part : partsOf(value)) {
                    if (isUnique(part.field)) addKey(keys, embeddedColumn(f, part));
                }
            }
            if (isUnique(f) && f.getTypeInfo().isBaseType()) addKey(keys, columnOf(f));
        }
        Annotation index = entity.getMetaInfo().getMetaAnnotation("Index");
        if (index != null) {
            for (Annotation each : index.getSiblings()) {
                Properties p = each.getProperties();
                if (p == null || !"true".equals(unquote(p.getProperty("unique")))) continue;
                String columns = unquote(p.getProperty("columnList"));
                if (columns == null || columns.trim().isEmpty()) continue;
                List<String> key = new ArrayList<String>();
                for (String c : columns.split(",")) {
                    // A column list may say a direction after the name.
                    String col = c.trim().split("\\s+")[0];
                    if (!col.isEmpty()) key.add(keyColumn(col, all));
                }
                if (!key.isEmpty() && !keys.contains(key)) keys.add(key);
            }
        }
        return keys;
    }

    private static boolean isUnique(Field f) {
        return f.hasAnnotation("unique") && !"false".equals(f.getAnnotationValue("unique"));
    }

    private static void addKey(List<List<String>> keys, String column) {
        List<String> key = new ArrayList<String>();
        key.add(column);
        if (!keys.contains(key)) keys.add(key);
    }

    /** Whether the columns hold a key the dataset says already, so that they are unique without a key of their own. */
    private static boolean holdsAKey(List<String> columns, List<String> primaryKey, List<List<String>> keys) {
        if (!primaryKey.isEmpty() && columns.containsAll(primaryKey)) return true;
        for (List<String> key : keys) if (columns.containsAll(key)) return true;
        return false;
    }

    /**
     * The keys of that kind (unique, primary) without those that hold a column the export leaves out
     * (omitted): such a key is dropped as a whole, and said. It would name a column that is not a field, and
     * the rest of it is another key, which is not unique (issue 245). Column names compare as the database's
     * do, ignoring case.
     */
    private List<List<String>> withoutLeftOut(
            Entity entity, String kind, List<List<String>> keys, List<String> omitted) {
        if (omitted.isEmpty()) return keys;
        Set<String> leftOut = new HashSet<String>();
        for (String column : omitted) leftOut.add(column.toLowerCase(java.util.Locale.ROOT));
        List<List<String>> out = new ArrayList<List<String>>();
        for (List<String> key : keys) {
            String hidden = null;
            for (String column : key) {
                if (leftOut.contains(column.toLowerCase(java.util.Locale.ROOT))) {
                    hidden = column;
                    break;
                }
            }
            if (hidden == null) {
                out.add(key);
                continue;
            }
            // A dataset without its primary key is worth a look; a unique key goes with the column the model hides.
            List<String> said = "primary".equals(kind) ? warnings : notes;
            said.add("[ossie] " + entity.getIdentity().getName() + ": the " + kind + " key [" + join(key, ", ")
                    + "] is not exported - it holds " + hidden + ", a column the export leaves out"
                    + " (omitted_columns).");
        }
        return out;
    }

    /**
     * A name of an @Index column list as the dataset's column, so that the key
     * names fields the dataset has: a property (seatNo) is its field's column; a
     * column (hall_id, or HALL_ID that @column wrote) is the column of the field
     * stored in it, in the case that field has; any other name is read as
     * Hibernate's naming reads it (seqCd is seq_cd).
     */
    private static String keyColumn(String name, List<Field> all) {
        for (Field f : all) {
            if (f.getName().equals(name)) return columnOf(f);
        }
        for (Field f : all) {
            String column = columnOf(f);
            if (column != null && column.equalsIgnoreCase(name)) return column;
        }
        return StringUtils.camelToSnake(name);
    }

    // ---- fields --------------------------------------------------------------------

    /** The column a value field is stored in, as the generated entity maps it. */
    private static String columnOf(Field f) {
        String declared = f.getAnnotationValue("column", "col", "db");
        if (declared != null && !declared.isEmpty()) return declared;
        String db = f.getDbColumnName();
        return db != null ? db : StringUtils.camelToSnake(f.getName());
    }

    private void field(Map<String, String> fields, Field f, String column, String path, EnumModel en) {
        if (fields.containsKey(column)) {
            // Two fields on one column: JPA would refuse the mapping unless one is read-only. Said, not hidden.
            warn("[ossie] " + (path != null ? path : f.getName()) + " maps to column " + column
                    + ", which is already exported; it is left out.");
            return;
        }
        StringBuilder b = new StringBuilder();
        b.append("      - name: ").append(plain(column)).append('\n');

        // A @formula column is computed by the database: its SQL is the
        // expression. A column name, or a formula the Ossie language can say,
        // is the portable sql; a formula it cannot say - one with a subquery -
        // keeps its SQL under the opaque ANSI_SQL name, which a consumer may
        // ignore, rather than a claim it would read and get wrong.
        String formula = f.getAnnotationValue("formula");
        String expression = formula != null && !formula.isEmpty() ? formula : OssieSql.column(column);
        // OSSIE_SQL_2026 makes / true division (5 / 2 is 2.5, apache/ossie#687); the
        // database divides integer columns as integers (2). A formula that divides
        // with an integer column means another thing in the portable language, so it
        // keeps its SQL under the opaque name - what the database computes (issue 157).
        boolean integerDivision = formula != null && dividesIntegers(formula, integerColumns);
        b.append(integerDivision ? opaque("        ", expression) : expression("        ", expression));

        EnumStorage stored = en == null ? null : storage(f, en, byName);
        String type = stored != null ? stored.datatype : ossieType(f);
        if (type != null) b.append("        datatype: ").append(type).append('\n');

        String label = f.getAnnotationValue("label", "desc", "description");
        String description = path != null ? path + (label != null && !label.trim().isEmpty() ? " - " + label.trim() : "") : label;
        if (description != null && !description.trim().isEmpty()) {
            b.append("        description: ").append(yaml(description)).append('\n');
        }
        String codes = stored == null ? null : stored.codes();
        List<String> terms = withTranslations(termsOf(f.getAnnotationValue("terms")), f.getAnnotation("label"));
        if (!terms.isEmpty()) {
            b.append("        ai_context:\n");
            if (codes != null) b.append("          instructions: ").append(yaml(codes)).append('\n');
            b.append("          synonyms: ").append(list(terms)).append('\n');
        } else if (codes != null) {
            b.append("        ai_context: ").append(yaml(codes)).append('\n');
        }

        Map<String, Object> ext = new LinkedHashMap<String, Object>();
        if (formula != null && !formula.isEmpty()) ext.put("formula", "database");
        String compute = f.getAnnotationValue("compute");
        if (compute != null) ext.put("compute", compute);
        String snapshot = f.getAnnotationValue("snapshot");
        if (snapshot != null) ext.put("snapshot", snapshot);
        if (f.hasAnnotation("statefield")) ext.put("lifecycle", true);
        String stamp = f.getAnnotationValue("stamp");
        if (stamp != null) ext.put("stamp", stamp);
        if (f.hasAnnotation("login")) ext.put("login", true);
        if (en != null) ext.put("enumeration", en.getIdentity().getName());
        // What each stored value means, as data: ai_context says it as a sentence a
        // program would have to parse (issue 174).
        if (stored != null && !stored.meaning.isEmpty()) ext.put("codes", stored.meaning);
        // The label in each other language, as data (issue 272): only when the
        // enumeration has label columns per language.
        if (stored != null && !stored.translated.isEmpty()) ext.put("code_labels", stored.translated);
        if (f.getTypeInfo().isMoney()) ext.put("value_type", "money");
        if (f.getTypeInfo().isQuantity()) ext.put("value_type", "quantity");
        if (!ext.isEmpty()) b.append(extension("        ", ext));
        fields.put(column, b.toString());
    }

    /** Each column of an embedded value that is not left out, named as @embedded(prefix) or the embeddable maps it. */
    private void embedded(Map<String, String> fields, Field owner, Entity value, Map<String, String> leftOut) {
        for (ValuePart part : partsOf(value)) {
            String column = embeddedColumn(owner, part);
            if (leftOutBy(column, leftOut) != null) continue;
            field(fields, part.field, column, owner.getName() + "." + part.path, enumOf(part.field));
        }
    }

    /** The fields of an embeddable that are columns, those of a value inside it included. */
    private List<ValuePart> partsOf(Entity value) {
        List<ValuePart> parts = new ArrayList<ValuePart>();
        for (ValuePart part : ValuePart.of(value, name -> ctx.findModelComponent(name, Entity.class))) {
            Field f = part.field;
            if (!f.getTypeInfo().isList() && (f.getTypeInfo().isBaseType() || enumOf(f) != null)) parts.add(part);
        }
        return parts;
    }

    /** The column a part of an embedded value is stored in: @embedded(prefix) goes before its name. */
    private static String embeddedColumn(Field owner, ValuePart part) {
        String prefix = owner.getAnnotationValue("embedded.prefix");
        if (prefix == null) {
            String v = owner.getAnnotationValue("embedded");
            if (v != null && !v.isEmpty()) prefix = v;
        }
        String column = part.prefixed(prefix);
        return column != null ? column : columnOf(part.field);
    }

    /**
     * A to-one reference: an Ossie relationship on its join column, and that
     * column as a field - the spec's own example keeps customer_id a field of
     * orders, so the join can be grouped and filtered on.
     *
     * No relationship names a column the export leaves out (leftOut), and no
     * field is written for one: the join column a marked field holds
     * (customerId: long @writeonly, @joinBy), or the value of a key that is left
     * out at the other end. A marked reference never comes here. A field that
     * holds the same identity on its own (customerId) is its own field, and is
     * exported or not by its own marks.
     *
     * A @OneToOne says so as the relationship's cardinality (apache/ossie #794);
     * absent, it is ManyToOne, which every other one is.
     *
     * @return the join columns of a one-to-one it wrote, which no two rows share; null for anything else
     */
    private List<String> reference(
            Map<String, String> fields,
            Entity from,
            Field f,
            Entity target,
            List<Field> all,
            Map<String, String> leftOut) {
        List<Field> keys = joinedKeys(f, target);
        List<String> fromColumns = joinColumns(f, keys, all);
        if (keys.isEmpty() || fromColumns.size() != keys.size()) return null;
        Field reference = referenceInKey(target);
        if (reference != null) {
            // A join on the rest of the key would find the rows of other keys too.
            warn("[ossie] " + from.getIdentity().getName() + "." + f.getName()
                    + " joins on the key of " + target.getIdentity().getName() + ", which holds the reference "
                    + reference.getName() + " - the relationship is not exported.");
            return null;
        }
        List<String> toColumns = new ArrayList<String>();
        for (Field k : keys) toColumns.add(columnOf(k));

        for (int i = 0; i < keys.size(); i++) {
            String by = leftOutBy(fromColumns.get(i), leftOut);
            List<String> said = by == null ? warnings : notes;
            if (by == null) by = keyLeftOutBy(target, keys.get(i));
            if (by == null) continue;
            said.add("[ossie] " + from.getIdentity().getName() + "." + f.getName() + " joins on " + fromColumns.get(i)
                    + ", which is " + by + " - the relationship is not exported.");
            return null;
        }

        // The join column as a field, where no field maps it (@joinBy reuses another's).
        for (int i = 0; i < keys.size(); i++) {
            if (fields.containsKey(fromColumns.get(i)) || heldByAField(fromColumns.get(i), all)) continue;
            field(
                    fields,
                    keys.get(i),
                    fromColumns.get(i),
                    f.getName() + " -> " + target.getIdentity().getName(),
                    enumOf(keys.get(i)));
        }

        String to = datasetNames.get(target);
        if (to == null) return null;
        StringBuilder r = new StringBuilder();
        r.append("  - name: ")
                .append(plain(datasetNames.get(from) + "_" + f.getName()))
                .append('\n');
        r.append("    from: ").append(plain(datasetNames.get(from))).append('\n');
        r.append("    to: ").append(plain(to)).append('\n');
        r.append("    from_columns: [").append(join(plain(fromColumns), ", ")).append("]\n");
        r.append("    to_columns: [").append(join(plain(toColumns), ", ")).append("]\n");
        boolean oneToOne = f.hasAnnotation("onetoone");
        if (oneToOne) r.append("    cardinality: OneToOne\n");
        relationships.add(r.toString());
        return oneToOne ? fromColumns : null;
    }

    /** The target's key fields a to-one reference joins on; none for a collection, or the side whose row holds no key. */
    private List<Field> joinedKeys(Field f, Entity target) {
        List<Field> keys = new ArrayList<Field>();
        if (f.hasAnnotation("onetomany") || f.hasAnnotation("manytomany")) return keys;
        Annotation oneToOne = f.getAnnotation("onetoone");
        if (oneToOne != null
                && oneToOne.getProperties() != null
                && oneToOne.getProperties().getProperty("mappedBy") != null) return keys;
        for (Field k : new ArrayList<Field>(target.getAllFieldListMap().values())) {
            if (isKey(k) && (k.getTypeInfo().isBaseType() || enumOf(k) != null)) keys.add(k);
        }
        return keys;
    }

    /**
     * The columns of this table a reference joins on, one for each key; none where @joinBy names no field. A
     * naming dictionary has written its names into the model: @column on a reference to one key, and each key's own.
     */
    private static List<String> joinColumns(Field f, List<Field> keys, List<Field> all) {
        List<String> columns = new ArrayList<String>();
        String declared = f.getAnnotationValue("column", "col", "db");
        String joinBy = f.getAnnotationValue("joinby", "joinfield");
        Field idField = idFieldOf(f, keys, all);
        if (declared != null && !declared.isEmpty() && keys.size() == 1) {
            columns.add(declared);
        } else if (joinBy != null && !joinBy.isEmpty()) {
            for (Field other : all) if (other.getName().equals(joinBy)) columns.add(columnOf(other));
        } else if (idField != null) {
            // The reference held by its identity (customerId): the join column is that field's.
            columns.add(columnOf(idField));
        } else {
            // JPA's own default: the field's name and the key's column.
            for (Field k : keys) {
                String column = StringUtils.camelToSnake(f.getName()) + "_" + columnOf(k);
                columns.add(inUpperCase(k) ? column.toUpperCase(java.util.Locale.ROOT) : column);
            }
        }
        return columns;
    }

    /** Whether a naming dictionary gave the column its name and writes the names in upper case. */
    private static boolean inUpperCase(Field f) {
        return f.getAnnotationValue(Field.PHYSICAL_COLUMN) != null
                && "upper".equals(System.getProperty(PhysicalNames.LETTER_CASE));
    }

    /** Whether a value field maps the join column itself: the identity beside it (customerId), or the one @joinBy names. */
    private boolean heldByAField(String column, List<Field> all) {
        for (Field f : all) {
            if (f.getTypeInfo().isList() || f.hasAnnotation("transient")) continue;
            if (!f.getTypeInfo().isBaseType() && enumOf(f) == null) continue;
            if (columnOf(f).equalsIgnoreCase(column)) return true;
        }
        return false;
    }

    /** The field that holds the reference by its identity - item's itemId - if the entity has one. */
    private static Field idFieldOf(Field ref, List<Field> targetKeys, List<Field> all) {
        if (targetKeys.size() != 1) return null;
        String key = targetKeys.get(0).getName();
        String idName = key.startsWith(ref.getName())
                ? key
                : ref.getName() + Character.toUpperCase(key.charAt(0)) + key.substring(1);
        for (Field f : all) {
            if (f.getName().equals(idName) && f.getTypeInfo().isBaseType()) return f;
        }
        return null;
    }

    private EnumModel enumOf(Field f) {
        if (f.getTypeInfo().isBaseType() || f.getTypeInfo().isList()) return null;
        return ctx.findModelComponent(f.getTypeInfo().getBaseTypeName(), EnumModel.class);
    }

    private Entity entityOf(Field f) {
        return ctx.findModelComponent(f.getTypeInfo().getBaseTypeName(), Entity.class);
    }

    // ---- metrics ----------------------------------------------------------------------

    /**
     * The metrics: of every domain, as Ossie metrics, each in its scope (core
     * spec, "Metric Scoping"). One whose aggregates all read one entity - also
     * arithmetic over that entity's metrics - is its dataset's: the measure
     * the relational interface (Layer 2) exposes on the dataset, written in
     * its metrics on its fields by their own names, and named
     * PurchaseOrder.revenue. Its fields and its metrics share one set of
     * names, so a metric named like one is refused and said, never renamed;
     * no domain is put before it. Only arithmetic over metrics of more than
     * one entity spans datasets and stays at the model root, where a name two
     * domains both use is qualified with its domain, as a dataset name is. It
     * reads a metric its dataset has as AGG(PurchaseOrder.revenue) (apache/ossie
     * #703); one that was refused is written out.
     */
    private void metrics(List<Written> datasets, Map<String, List<String>> ofDataset, List<String> ofModel) {
        Map<String, Written> byName = new LinkedHashMap<String, Written>();
        for (Written w : datasets) byName.put(w.name, w);
        Map<String, Unit> byDomain = new LinkedHashMap<String, Unit>();
        for (Unit u : domainUnits) if (!byDomain.containsKey(u.domain)) byDomain.put(u.domain, u);
        // A dataset's metrics so far, by their name in lower case: the name and its domain.
        Map<String, Map<String, String[]>> named = new LinkedHashMap<String, Map<String, String[]>>();
        List<Unit> rootDomains = new ArrayList<Unit>();
        List<OssieMetrics.Metric> root = new ArrayList<OssieMetrics.Metric>();
        Map<String, Integer> seen = new LinkedHashMap<String, Integer>();
        for (final Unit u : byDomain.values()) {
            Map<String, String> declared = u.model.getMetrics();
            if (declared == null || declared.isEmpty()) continue;
            read(u);
            OssieMetrics reader = new OssieMetrics(modelOf(u));
            for (Map.Entry<String, String> d : declared.entrySet()) {
                OssieMetrics.Metric m = reader.read(d.getKey(), d.getValue());
                if (m == null) continue;
                if (m.datasets.size() != 1) {
                    rootDomains.add(u);
                    root.add(m);
                    seen.put(m.name, seen.containsKey(m.name) ? seen.get(m.name) + 1 : 1);
                    continue;
                }
                String ds = m.datasets.get(0);
                if (!named.containsKey(ds)) named.put(ds, new LinkedHashMap<String, String[]>());
                String clash = clash(byName.get(ds), named.get(ds), m.name);
                if (clash != null) {
                    warn("[ossie] [" + u.domain + "] metric " + m.name + ": " + clash + "; it is left out.");
                    continue;
                }
                named.get(ds).put(m.name.toLowerCase(java.util.Locale.ROOT), new String[] {m.name, u.domain});
                m.measure = OssieSql.column(ds) + "." + m.name;
                if (!ofDataset.containsKey(ds)) ofDataset.put(ds, new ArrayList<String>());
                ofDataset.get(ds).add(metric("      ", m.name, u, m, m.local));
            }
            for (String p : reader.problems()) warn("[ossie] [" + u.domain + "] " + p);
        }
        for (int i = 0; i < root.size(); i++) {
            OssieMetrics.Metric m = root.get(i);
            Unit u = rootDomains.get(i);
            // An ANSI_SQL entry is run as it is, and no database has AGG: there each metric is written out.
            String sql = OssieSql.portable(m.byName) ? m.byName : m.sql;
            ofModel.add(metric("  ", seen.get(m.name) > 1 ? u.domain + "_" + m.name : m.name, u, m, sql));
        }
    }

    /**
     * Why the dataset cannot take a metric of that name, or null. Its fields and
     * metrics share one set of names, which a query reads in any case.
     */
    private static String clash(Written dataset, Map<String, String[]> metrics, String name) {
        for (String field : dataset.fields) {
            if (field.equalsIgnoreCase(name)) {
                return dataset.name + " has a field " + field
                        + ", and a dataset's fields and metrics share one set of names - rename the metric";
            }
        }
        String[] other = metrics.get(name.toLowerCase(java.util.Locale.ROOT));
        if (other == null) return null;
        return dataset.name + " already has a metric " + other[0] + ", from domain " + other[1]
                + " - rename the metric";
    }

    /** One metric, its entry at the indent of the section it is in: the model root's, or a dataset's. */
    private String metric(String indent, String name, Unit u, OssieMetrics.Metric m, String sql) {
        String in = indent + "  ";
        StringBuilder b = new StringBuilder();
        b.append(indent).append("- name: ").append(plain(name)).append('\n');
        // Aggregates, AGG, CASE WHEN, CAST, NULLIF and comparisons: all of
        // it in the Ossie language, so declared as such.
        b.append(expression(in, sql));
        if (m.label != null && !m.label.isEmpty())
            b.append(in).append("description: ").append(yaml(m.label)).append('\n');
        if (m.datatype != null)
            b.append(in).append("datatype: ").append(m.datatype).append('\n');
        if (!m.terms.isEmpty())
            b.append(in)
                    .append("ai_context:\n")
                    .append(in)
                    .append("  synonyms: ")
                    .append(list(m.terms))
                    .append('\n');
        Map<String, Object> ext = new LinkedHashMap<String, Object>();
        ext.put("domain", u.domain);
        ext.put("declared", m.declared);
        // What the application counts and a reader of the table would not: the filter is on the dataset.
        for (String ds : m.datasets) if (filtered.contains(ds)) ext.put("dataset_row_filter", true);
        b.append(extension(in, ext));
        return b.toString();
    }

    /** What a metric line may name, answered from the exported model: the entities of the metric's domain first. */
    private OssieMetrics.Model modelOf(final Unit u) {
        return new OssieMetrics.Model() {
            public String dataset(String entity) {
                Entity e = entity(entity);
                return e == null ? null : datasetNames.get(e);
            }

            public String column(String entity, String field) {
                Field f = field(entity, field);
                if (f == null || f.getTypeInfo().isList()) return null;
                if (parentWith(entity, field) != null) return null;
                // Only what the dataset exports: no transient, password, write-only or @sensitive column.
                if (f.hasAnnotation("transient") || leftOut(f)) return null;
                if (leftOutBy(columnOf(f), leftOutOf.get(entity(entity))) != null) return null;
                if (!f.getTypeInfo().isBaseType() && enumOf(f) == null) return null;
                return OssieSql.column(columnOf(f));
            }

            @Override
            public String noColumn(String entity, String field) {
                Entity parent = parentWith(entity, field);
                if (parent == null) return OssieMetrics.Model.super.noColumn(entity, field);
                String of = parent.getIdentity().getName();
                return entity + "." + field + " is a column of " + of + "'s table and not of " + entity
                        + "'s (JOINED), and a metric reads the one table of its dataset"
                        + (isTable(parent) ? " - write " + of + "." + field : "");
            }

            private Entity parentWith(String entity, String field) {
                Map<String, Entity> elsewhere = inParentsTable.get(entity(entity));
                return elsewhere == null ? null : elsewhere.get(field);
            }

            public String datatype(String entity, String field) {
                Field f = field(entity, field);
                if (f == null) return null;
                EnumModel en = enumOf(f);
                return en != null ? storage(f, en, byName).datatype : ossieType(f);
            }

            public String enumLiteral(String entity, String field, String constant) {
                Field f = field(entity, field);
                EnumModel en = f == null ? null : enumOf(f);
                return en == null ? null : storage(f, en, byName).literal.get(constant);
            }

            public boolean isEnum(String entity, String field) {
                Field f = field(entity, field);
                return f != null && enumOf(f) != null;
            }

            public String keyColumn(String entity) {
                List<String> key = primaryKeys.get(entity(entity));
                return key == null || key.isEmpty() ? null : OssieSql.column(key.get(0));
            }

            // The same object on purpose: the metric's own domain's entity wins over another's of that name.
            @SuppressWarnings("ReferenceEquality")
            private Entity entity(String name) {
                Entity other = null;
                for (Entity e : datasetNames.keySet()) {
                    if (!e.getIdentity().getName().equals(name)) continue;
                    if (u.model.getEntityModels() != null
                            && u.model.getEntityModels().findByName(name) == e) return e;
                    other = e;
                }
                return other;
            }

            private Field field(String entity, String field) {
                Entity e = entity(entity);
                return e == null ? null : (Field) e.getAllFieldListMap().get(field);
            }
        };
    }

    /**
     * How an enum field is stored, as the generated entity maps it: by its
     * @db code (a converter), by its name (@jpa:Enumerated(EnumType.STRING)),
     * or - neither said - by its ordinal, JPA's default. MyBatis stores the name where there is no code.
     */
    private static final class EnumStorage {
        String datatype;
        /** constant -> the SQL literal stored for it. */
        final Map<String, String> literal = new LinkedHashMap<String, String>();
        /** stored value -> what it means, for the reader. */
        final Map<String, String> meaning = new LinkedHashMap<String, String>();
        /**
         * stored value -> language -> the label in it, from the label column's
         * translation columns (label_en, label_ja); empty when the enumeration
         * has none, and a code without any translation is not in it.
         */
        final Map<String, Map<String, String>> translated = new LinkedHashMap<String, Map<String, String>>();

        String codes() {
            if (meaning.isEmpty()) return null;
            List<String> parts = new ArrayList<String>();
            for (Map.Entry<String, String> m : meaning.entrySet()) {
                String part = m.getKey().equals(m.getValue()) ? m.getKey() : m.getKey() + " = " + m.getValue();
                Map<String, String> other = translated.get(m.getKey());
                if (other != null && !other.isEmpty()) {
                    List<String> each = new ArrayList<String>();
                    for (Map.Entry<String, String> t : other.entrySet()) each.add(t.getKey() + ": " + t.getValue());
                    part += " (" + join(each, ", ") + ")";
                }
                parts.add(part);
            }
            return "Codes: " + join(parts, ", ");
        }
    }

    private static EnumStorage storage(Field f, EnumModel en, boolean named) {
        EnumStorage s = new EnumStorage();
        List<Field> enumFields = en.getFieldItems().getItemList();
        String db = en.getMetaInfo().getMetaAnnotationValue("db");
        int codeAt = -1;
        int labelAt = -1;
        for (int i = 0; i < enumFields.size(); i++) {
            String n = enumFields.get(i).getName();
            if (n.equals(db)) codeAt = i;
            else if (labelAt < 0 && (n.equalsIgnoreCase("label") || n.equalsIgnoreCase("name") || n.equalsIgnoreCase("desc"))) labelAt = i;
        }
        String enumerated = f.getAnnotationValue("jpa:Enumerated", "jpa:enumerated");
        boolean byName = codeAt < 0
                && (named
                        || (enumerated != null
                                && enumerated.toUpperCase(java.util.Locale.ROOT).contains("STRING")));
        s.datatype = codeAt >= 0 ? ossieType(enumFields.get(codeAt)) : byName ? "String" : "Integer";
        boolean text = "String".equals(s.datatype);
        if (en.getEnumConstantItems() == null) return s;
        // The label column in other languages (issue 272): the columns named
        // <label column>_<language> beside the one picked above.
        Map<String, Map<String, String>> translations = labelAt < 0
                ? Collections.<String, Map<String, String>>emptyMap()
                : EnumLabelColumns.translations(en, enumFields.get(labelAt));
        int ordinal = 0;
        for (EnumConstant c : en.getEnumConstantItems().getItemList()) {
            List<String> values = new ArrayList<String>();
            for (EnumConstant.ConstructParam p : c.getConstructParamList()) values.add(unquote(String.valueOf(p)).trim());
            String name = c.getIdentity().getName();
            String stored = codeAt >= 0 && codeAt < values.size() ? values.get(codeAt)
                    : byName ? name : String.valueOf(ordinal);
            String label = labelAt >= 0 && labelAt < values.size() ? values.get(labelAt) : name;
            s.literal.put(name, text ? "'" + stored.replace("'", "''") + "'" : stored);
            s.meaning.put(stored, codeAt < 0 && !byName ? name + (label.equals(name) ? "" : " (" + label + ")") : label);
            Map<String, String> other = translations.get(name);
            if (other != null && !other.isEmpty()) s.translated.put(stored, other);
            else s.translated.remove(stored);
            ordinal++;
        }
        return s;
    }

    /** @terms(order, purchase): the business's words for a thing, as Ossie synonyms. */
    private static List<String> termsOf(String value) {
        return value == null ? new ArrayList<String>() : OssieMetrics.terms("@terms(" + value + ")");
    }

    /**
     * The business's words, then the label in each other language
     * (@label(en="Unit cost")): another name the same thing is asked by, so a
     * question in that language finds it. Each once.
     */
    private static List<String> withTranslations(List<String> terms, io.elasticore.base.model.core.Annotation label) {
        List<String> out = new ArrayList<String>(terms);
        for (String t :
                io.elasticore.base.model.core.LabelTranslations.of(label).values()) {
            if (!out.contains(t)) out.add(t);
        }
        return out;
    }

    private static String list(List<String> items) {
        List<String> quoted = new ArrayList<String>();
        for (String s : items) quoted.add(yaml(s));
        return "[" + join(quoted, ", ") + "]";
    }

    // ---- types -----------------------------------------------------------------------

    /**
     * The DSL's value types in Ossie's portable vocabulary (core spec, "Data
     * types"). The table in the DSL guide says the same, type by type. A
     * field's kind for a screen starts from it (FieldFacts.kind).
     */
    public static String ossieType(Field field) {
        // A JSON column is text to the database but not a string to anyone
        // reading it; a large binary is nothing the vocabulary has a word for.
        String columnDef = field.getAnnotationValue("columndef");
        if (columnDef != null
                && columnDef.trim().toLowerCase(java.util.Locale.ROOT).startsWith("json")) return "Opaque";

        BaseFieldType t = field.getTypeInfo().getBaseFieldType();
        if (t == null) return "Opaque";
        switch (t) {
            case STRING:
                return "String";
            case P_INT:
            case P_LONG:
            case INTEGER:
            case LONG:
            case BIGINTEGER:
            case QUANTITY:
                return "Integer";
            case BIGDECIMAL:
            case MONEY:
                return "Decimal";
            case P_FLOAT:
            case P_DOUBLE:
            case FLOAT:
            case DOUBLE:
                return "Float";
            case P_BOOLEAN:
            case BOOLEAN:
                return "Boolean";
            case DATE:
            case LocalDate:
                return "Date";
            case TIME:
            case LocalTime:
                return "Time";
            case DATETIME:
            case LocalDateTime:
                return "DateTime";
            case INSTANT:
                return "DateTimeTz";
            default:
                return "Opaque";
        }
    }

    // ---- text ------------------------------------------------------------------------

    private void customExtension(String indent, Map<String, Object> data) {
        out.append(extension(indent, data));
    }

    /**
     * An expression object (core spec, "Expression"): what the Ossie language
     * says is the top-level sql - the portable OSSIE_SQL_2026 form, which needs
     * no dialect named - and only what it cannot say is a nonportable_dialects entry, under
     * the opaque ANSI_SQL. The text of the expression is written as given.
     */
    private static String expression(String indent, String sql) {
        if (!OssieSql.portable(sql)) return opaque(indent, sql);
        StringBuilder b = new StringBuilder();
        b.append(indent).append("expression:\n");
        b.append(indent).append("  sql: ").append(yaml(sql)).append('\n');
        return b.toString();
    }

    /**
     * The SQL under the opaque dialect name: what the database runs, which a consumer may ignore.
     * The list is nonportable_dialects since apache/ossie #817 (it was dialects before).
     */
    private static String opaque(String indent, String sql) {
        StringBuilder b = new StringBuilder();
        b.append(indent).append("expression:\n");
        b.append(indent).append("  nonportable_dialects:\n");
        b.append(indent).append("    - dialect: ").append(OssieSql.OPAQUE).append('\n');
        b.append(indent).append("      expression: ").append(yaml(sql)).append('\n');
        return b.toString();
    }

    /** The columns of the entity being exported that hold an integer (int, long). */
    private java.util.Set<String> integerColumns = java.util.Collections.emptySet();

    private static java.util.Set<String> integerColumnsOf(List<Field> fields) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        for (Field f : fields) {
            if (f.getTypeInfo() == null || f.getTypeInfo().isList()) continue;
            io.elasticore.base.model.entity.BaseFieldType t = f.getTypeInfo().getBaseFieldType();
            if (t == null) continue;
            switch (t) {
                case P_INT:
                case P_LONG:
                case INTEGER:
                case LONG:
                case BIGINTEGER:
                    out.add(columnOf(f).toLowerCase(java.util.Locale.ROOT));
                    break;
                default:
                    break;
            }
        }
        return out;
    }

    private static final java.util.regex.Pattern IDENTIFIER = java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /** Whether the formula divides (a / outside its literals) and names an integer column. */
    static boolean dividesIntegers(String formula, java.util.Set<String> integerColumns) {
        String bare = formula.replaceAll("'(?:[^']|'')*'", " ");
        if (bare.indexOf('/') < 0) return false;
        java.util.regex.Matcher m = IDENTIFIER.matcher(bare);
        while (m.find()) {
            if (integerColumns.contains(m.group().toLowerCase(java.util.Locale.ROOT))) return true;
        }
        return false;
    }

    /**
     * nonportable_extensions with one ELASTICORE entry. data is an object, as
     * the spec (0.3.0.dev0, since apache/ossie#522) says: the JSON of it, a
     * YAML flow mapping whose every string is double-quoted - so a code such
     * as NO stays a string, not a boolean.
     */
    private static String extension(String indent, Map<String, Object> data) {
        StringBuilder b = new StringBuilder();
        b.append(indent).append("nonportable_extensions:\n");
        b.append(indent).append("  - vendor_name: ").append(VENDOR).append('\n');
        b.append(indent).append("    data: ").append(json(data)).append('\n');
        return b.toString();
    }

    private static Map<String, String> keyValues(Annotation a) {
        Map<String, String> out = new TreeMap<String, String>();
        if (a == null) return out;
        if (a.getProperties() != null) {
            for (String k : a.getProperties().stringPropertyNames()) out.put(k.trim(), unquote(a.getProperties().getProperty(k)).trim());
        } else if (a.getValue() != null) {
            for (String part : a.getValue().split(",")) {
                String[] kv = part.split("=", 2);
                if (kv.length == 2) out.put(kv[0].trim(), unquote(kv[1]).trim());
                else if (!kv[0].trim().isEmpty()) out.put("*", unquote(kv[0]).trim());
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    static String json(Object v) {
        if (v == null) return "null";
        if (v instanceof Boolean || v instanceof Number) return String.valueOf(v);
        if (v instanceof Map) {
            StringBuilder b = new StringBuilder("{");
            for (Map.Entry<Object, Object> e : ((Map<Object, Object>) v).entrySet()) {
                if (b.length() > 1) b.append(", ");
                b.append(json(String.valueOf(e.getKey()))).append(": ").append(json(e.getValue()));
            }
            return b.append('}').toString();
        }
        if (v instanceof Iterable) {
            StringBuilder b = new StringBuilder("[");
            for (Object o : (Iterable<Object>) v) {
                if (b.length() > 1) b.append(", ");
                b.append(json(o));
            }
            return b.append(']').toString();
        }
        String s = String.valueOf(v);
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    /** A YAML double-quoted scalar: any text, safely. */
    static String yaml(String text) {
        return YamlText.quoted(text.trim());
    }

    /** An identifier as is, quoted only when YAML would read it otherwise (a quoted @table, a dash, no, on, null). */
    static String plain(String name) {
        return name != null && name.matches("[A-Za-z_][A-Za-z0-9_.$]*") && YamlText.readsAsWritten(name)
                ? name
                : yaml(String.valueOf(name));
    }

    private static List<String> plain(List<String> names) {
        List<String> out = new ArrayList<String>();
        for (String n : names) out.add(plain(n));
        return out;
    }

    private static String identifier(String text) {
        String s = text.replaceAll("[^A-Za-z0-9_]", "_");
        return s.isEmpty() ? "model" : s;
    }

    private static String unquote(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.length() >= 2 && (t.startsWith("\"") && t.endsWith("\"") || t.startsWith("'") && t.endsWith("'"))) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }

    private static String join(List<String> items, String sep) {
        StringBuilder b = new StringBuilder();
        for (String s : items) {
            if (b.length() > 0) b.append(sep);
            b.append(s);
        }
        return b.toString();
    }

    private void write(File file) throws IOException {
        // UTF-8, never the platform charset: that is MS949 on the machine this
        // framework is developed on, and Korean labels come out corrupted.
        // Written only when it changed: a file watcher takes a rewrite with the
        // same bytes for a change (issue 450).
        FileWrites.writeIfChanged(file.toPath(), out.toString().getBytes(StandardCharsets.UTF_8));
    }
}
