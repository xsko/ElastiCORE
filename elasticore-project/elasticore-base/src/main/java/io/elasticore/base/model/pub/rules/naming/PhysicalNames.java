package io.elasticore.base.model.pub.rules.naming;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.entity.TypeInfo;
import io.elasticore.base.model.enums.EnumModel;
import io.elasticore.base.model.port.Port;
import io.elasticore.base.model.pub.rules.ModelCheck;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.model.pub.rules.ValuePart;
import io.elasticore.base.model.pub.rules.mybatis.MyBatisSql;
import io.elasticore.base.model.pub.rules.schema.Column;
import io.elasticore.base.model.pub.rules.schema.Database;
import io.elasticore.base.model.pub.rules.schema.DdlConfig;
import io.elasticore.base.model.pub.rules.schema.Schema;
import io.elasticore.base.model.pub.rules.schema.Table;
import io.elasticore.base.model.repo.Method;
import io.elasticore.base.model.repo.Repository;
import io.elasticore.base.util.ConsoleLog;
import io.elasticore.base.util.StringUtils;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The physical names a naming dictionary gives the model (elasticore { naming }, issue 326): each table and
 * column takes the name its words abbreviate to, written into the model as the @table and @column a developer
 * would have written - so the entities, the mapper XML, the DDL, schema.yml, the diagrams and the semantic model
 * all read the same one. A name the DSL gives itself stays.
 *
 * <pre>
 * elasticore {
 *     naming {
 *         dictionary = 'meta/words.yml'
 *         table = '{area}_{words}'
 *         unknownWord = 'fail'          // warn | snake
 *         letterCase = 'upper'          // lower
 *     }
 * }
 * </pre>
 *
 * Once per run, after the model is loaded: {@link #apply} before the domain rules shape the references, {@link
 * #settle} after, when every column is there to be checked. For the 3.0 code over JPA and MyBatis: a MongoDB
 * document keeps the names of its properties.
 */
public final class PhysicalNames {

    public static final String DICTIONARY = "elasticore.naming.dictionary";
    public static final String TABLE = "elasticore.naming.table";
    public static final String UNKNOWN_WORD = "elasticore.naming.unknownWord";
    public static final String LETTER_CASE = "elasticore.naming.letterCase";

    private static final Pattern IDENTIFIER = Pattern.compile("[\\p{L}_$][\\p{L}\\p{N}_$]*");

    private final NamingDictionary dictionary;

    /** The dictionary as the messages name it. */
    private final String file;

    private final String tablePattern;
    private final String unknownWord;
    private final boolean upper;

    private final Map<String, Entity> entities = new HashMap<String, Entity>();
    private final IdentityHashMap<Entity, String> domains = new IdentityHashMap<Entity, String>();
    private final Set<String> enums = new HashSet<String>();

    /** The fields whose column, and the entities whose table, the dictionary did not name. */
    private final Set<Object> given = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());

    /** What a field's column would be without the dictionary; more than one where a setting decides it. */
    private final IdentityHashMap<Field, List<String>> before = new IdentityHashMap<Field, List<String>>();

    /** The prefix an @embedded relation had. */
    private final IdentityHashMap<Field, String> prefixes = new IdentityHashMap<Field, String>();

    /** What the tables and columns would be without the dictionary, by the name they have; lower case. */
    private final Map<String, Set<String>> tablesBefore = new HashMap<String, Set<String>>();

    private final Map<String, Set<String>> columnsBefore = new HashMap<String, Set<String>>();

    private final Set<String> unknown = new TreeSet<String>();

    /** What was said, once each. */
    private final Set<String> said = new HashSet<String>();

    private PhysicalNames(NamingDictionary dictionary, String file, String table, String unknownWord, boolean upper) {
        this.dictionary = dictionary;
        this.file = file;
        this.tablePattern = table;
        this.unknownWord = unknownWord;
        this.upper = upper;
    }

    /**
     * What the build says in elasticore { naming }, or null when it says nothing. A setting that is not one, or
     * a dictionary that cannot be read, is an IllegalArgumentException that says why.
     */
    public static PhysicalNames configured() {
        String dictionary = System.getProperty(DICTIONARY, "").trim();
        String table = System.getProperty(TABLE, "").trim();
        String unknownWord = System.getProperty(UNKNOWN_WORD, "").trim();
        String letterCase = System.getProperty(LETTER_CASE, "").trim();
        if (dictionary.isEmpty()) {
            if (table.isEmpty() && unknownWord.isEmpty() && letterCase.isEmpty()) return null;
            throw new IllegalArgumentException("naming: no dictionary is named - dictionary = 'meta/words.yml'");
        }
        if (!Arrays.asList("", "fail", "warn", "snake").contains(unknownWord)) {
            throw new IllegalArgumentException("naming: unknownWord = '" + unknownWord + "' - fail, warn or snake");
        }
        if (!Arrays.asList("", "upper", "lower").contains(letterCase)) {
            throw new IllegalArgumentException("naming: letterCase = '" + letterCase + "' - upper or lower");
        }
        if (table.isEmpty()) table = "{words}";
        if (!table.matches("[\\p{L}\\p{N}_]*(\\{area}[\\p{L}\\p{N}_]*)?\\{words}[\\p{L}\\p{N}_]*")) {
            throw new IllegalArgumentException("naming: table = '" + table
                    + "' - {words}, with {area} before it where the names start with one ('{area}_{words}')");
        }
        File at = new File(dictionary);
        return new PhysicalNames(
                NamingDictionary.read(at),
                relative(at),
                table,
                unknownWord.isEmpty() ? "fail" : unknownWord,
                "upper".equals(letterCase));
    }

    /** The file as the build names it: from the project's folder, when it is in it. */
    private static String relative(File file) {
        String path = file.getAbsolutePath().replace('\\', '/');
        String root = new File(System.getProperty("elasticore.base.path", ""))
                        .getAbsolutePath()
                        .replace('\\', '/')
                + "/";
        return path.startsWith(root) ? path.substring(root.length()) : path;
    }

    /** The setting in one line, for the run's log. */
    public String describe() {
        return file + ", tables " + tablePattern + (upper ? ", in upper case" : "");
    }

    /** Whether the names are written in upper case. */
    public boolean upperCase() {
        return upper;
    }

    /** Whether the model has tables to name: a relational domain's. */
    public static boolean appliesTo(ECoreModel model) {
        RulesConfig.Persistence p = RulesConfig.persistenceOfMode(model.getConfig("mode", "jpa"));
        return p == RulesConfig.Persistence.JPA || p == RulesConfig.Persistence.MYBATIS;
    }

    // ---- the names --------------------------------------------------------------------

    /** Names every table and column of the models that the DSL does not name itself. */
    public void apply(List<ECoreModel> models) {
        List<ECoreModel> named = relational(models);
        for (ECoreModel model : models) {
            for (Entity e : entitiesOf(model)) {
                entities.put(nameOf(e), e);
                domains.put(e, model.getInternalDomainName());
            }
            if (model.getEnumModels() == null) continue;
            ModelComponentItems<EnumModel> all = model.getEnumModels().getItems();
            for (int i = 0; i < all.size(); i++)
                enums.add(all.get(i).getIdentity().getName());
        }
        for (ECoreModel model : models) if (!named.contains(model)) sayDocuments(model, named.isEmpty());
        // A relation's column ends in its target's key: the values first, in every domain.
        for (ECoreModel m : named) for (Entity e : entitiesOf(m)) for (Field f : fieldsOf(e)) nameValue(e, f);
        for (ECoreModel m : named) for (Entity e : entitiesOf(m)) for (Field f : fieldsOf(e)) nameRelation(e, f);
        for (ECoreModel m : named) for (Entity e : entitiesOf(m)) nameTable(m, e);
        for (ECoreModel m : named) {
            // MyBatis reads no collection kept in a table of its own.
            if (RulesConfig.mybatis(m.getConfig("mode"))) continue;
            for (Entity e : entitiesOf(m)) for (Field f : fieldsOf(e)) nameCollection(m, e, f);
        }
        for (ECoreModel m : named) nameQueries(m);
        if (!unknown.isEmpty() && !"snake".equals(unknownWord)) {
            ConsoleLog.printWarn("[elcore3] naming: " + unknown.size() + " word(s) are not in " + file + ": "
                    + String.join(", ", unknown));
        }
    }

    /** The models with tables, each once: the shared context may offer one twice. */
    private static List<ECoreModel> relational(List<ECoreModel> models) {
        List<ECoreModel> out = new ArrayList<ECoreModel>();
        for (ECoreModel m : models) if (appliesTo(m) && !out.contains(m)) out.add(m);
        return out;
    }

    private static void sayDocuments(ECoreModel model, boolean alone) {
        String message = "[" + model.getInternalDomainName()
                + "] elasticore { naming } names tables and columns - the documents of a MongoDB domain keep the names of"
                + " the model";
        // Beside a relational domain the setting is at work, and this only says where it is not.
        if (alone) ConsoleLog.storeLog("DSL_WARN", message);
        else System.out.println("[elcore3] naming    : " + message);
    }

    private void nameValue(Entity e, Field f) {
        if (!isValue(f)) return;
        String explicit = explicit(f);
        boolean base = f.getTypeInfo().isBaseType();
        String today = base ? StringUtils.camelToSnake(f.getName()) : spring(f.getName());
        if (explicit != null) {
            // JPA's @Column of an enumeration takes no name from the DSL without a dictionary.
            before.put(f, base ? Collections.singletonList(explicit) : Arrays.asList(explicit, today));
            keep(f, explicit);
            return;
        }
        before.put(f, Collections.singletonList(today));
        List<String> name = abbreviated(NamingDictionary.words(f.getName()), place(e, f), "@column");
        if (name == null) {
            keep(f, today);
            return;
        }
        String type = typeOf(f);
        NamingDictionary.ClassWord ends = dictionary.classWord(name);
        if (ends == null && dictionary.defaultFor(type) != null) {
            name.addAll(Arrays.asList(dictionary.defaultFor(type).split("_")));
        } else if (ends != null && !ends.types.isEmpty() && !ends.types.contains(type)) {
            say(place(e, f) + ": a name ending in '" + ends.word + "' (" + ends.abbreviation + ") is for "
                    + String.join(", ", ends.types) + " in " + file + ", and the field is " + type
                    + " - name or type it otherwise, or name its column with @column");
        }
        column(f, cased(String.join("_", name)));
    }

    private void nameRelation(Entity e, Field f) {
        Entity target =
                f.getTypeInfo() == null || unmapped(f) || f.getTypeInfo().isList() ? null : entityOf(f);
        if (target == null) return;
        if (embeddable(target)) {
            namePrefix(e, f);
            return;
        }
        if (!holdsKey(f)) return;
        if (explicit(f) != null) {
            keep(f, explicit(f));
            return;
        }
        Field key = keyOf(target);
        if (key == null) {
            sayKey(place(e, f), target);
            return;
        }
        // JPA's name, and those referenceColumn gives the reference (IdReferences).
        String snake = StringUtils.camelToSnake(f.getName());
        String identity = key.getName().startsWith(f.getName())
                ? key.getName()
                : f.getName()
                        + Character.toUpperCase(key.getName().charAt(0))
                        + key.getName().substring(1);
        before.put(
                f,
                Arrays.asList(
                        spring(f.getName()) + "_" + before.get(key).get(0),
                        snake + "_id",
                        StringUtils.camelToSnake(identity)));
        List<String> name = abbreviated(NamingDictionary.words(f.getName()), place(e, f), "@column");
        if (name == null) keep(f, spring(f.getName()) + "_" + columnOf(key));
        else column(f, cased(behind(name, columnOf(key))));
    }

    /** The prefix of an embedded value, ship in @embedded(ship), is a word like any other. */
    private void namePrefix(Entity e, Field f) {
        String prefix = prefixOf(f);
        if (prefix == null) return;
        prefixes.put(f, prefix);
        List<String> name =
                abbreviated(NamingDictionary.words(prefix), place(e, f) + ", @embedded(" + prefix + ")", null);
        String now = name == null ? prefix : String.join("_", name);
        if (name != null || upper) now = cased(now);
        f.getAnnotationMap().put("embedded", Annotation.create("embedded", now));
    }

    private void nameTable(ECoreModel model, Entity e) {
        if (!hasTable(e)) return;
        Map<String, Annotation> meta = e.getMetaInfo().getMetaAnnotationMap();
        String explicit = e.getMetaInfo().getMetaAnnotationValue("table", "immutable");
        if (explicit != null) {
            given.add(e);
            if (upper && meta.containsKey("table")) meta.put("table", Annotation.create("table", cased(explicit)));
            return;
        }
        String today = StringUtils.camelToSnake(nameOf(e));
        String name = tableName(model, e);
        if (name == null) given.add(e);
        meta.put("table", Annotation.create("table", cased(name == null ? today : name)));
        String prefix = model.getConfig("table.prefix", "");
        add(tablesBefore, prefix + e.getTableName(), prefix + today);
        add(tablesBefore, prefix + e.getTableName(), prefix + spring(nameOf(e)));
    }

    private String tableName(ECoreModel model, Entity e) {
        String domain = model.getInternalDomainName();
        String area = "";
        if (tablePattern.contains("{area}")) {
            area = dictionary.area(domain);
            if (area == null) {
                say("[" + domain + "] naming: " + file + " has no area for the domain - area: " + domain + ": ...");
                return null;
            }
        }
        List<String> name = abbreviated(wordsOf(e), "[" + domain + "] " + nameOf(e), "@table");
        if (name == null) return null;
        return tablePattern.replace("{area}", area).replace("{words}", String.join("_", name));
    }

    /**
     * The words of an entity's name - without its domain's in front, where the area code says the domain already:
     * PolicyQuote of the domain policy is PL_QUOT.
     */
    private List<String> wordsOf(Entity e) {
        List<String> words = NamingDictionary.words(nameOf(e));
        if (!tablePattern.contains("{area}")) return words;
        List<String> domain = NamingDictionary.words(domains.get(e));
        int n = domain.size();
        return words.size() > n && words.subList(0, n).equals(domain) ? words.subList(n, words.size()) : words;
    }

    /**
     * The table of a collection JPA keeps apart: the join table of a @ManyToMany or a @OneToMany without
     * mappedBy, and a list of enumeration codes. It is named after its owner's table and the field, its columns
     * after the keys of the two entities, or the code.
     */
    private void nameCollection(ECoreModel model, Entity e, Field f) {
        if (f.getTypeInfo() == null || !f.getTypeInfo().isList() || unmapped(f) || !hasTable(e)) return;
        Entity target = entityOf(f);
        boolean codes = enums.contains(f.getTypeInfo().getCoreItemType());
        if (target == null ? !codes : embeddable(target) || !holdsKey(f)) return;
        Field key = keyOf(e);
        Field other = target == null ? null : keyOf(target);
        String place = place(e, f);
        if (key == null || (target != null && other == null)) {
            sayKey(place, key == null ? e : target);
            return;
        }
        List<String> name = abbreviated(NamingDictionary.words(f.getName()), place, null);
        List<String> owner = abbreviated(wordsOf(e), place, null);
        List<String> held = target == null ? name : abbreviated(wordsOf(target), place, null);
        if (name == null || owner == null || held == null) return;

        String ownerColumn = behind(owner, columnOf(key));
        String item;
        if (target != null) {
            item = behind(held, columnOf(other));
            // Rows of the same kind: the field says which side this is.
            if (item.equalsIgnoreCase(ownerColumn)) item = String.join("_", name) + "_" + columnOf(other);
        } else {
            item = String.join("_", name);
            String code = dictionary.defaultFor("enum");
            if (dictionary.classWord(name) == null && code != null) item = item + "_" + code;
        }
        String table = model.getConfig("table.prefix", "") + e.getTableName() + "_" + String.join("_", name);
        Properties p = new Properties();
        p.setProperty("name", cased(table));
        p.setProperty("owner", cased(ownerColumn));
        p.setProperty("target", cased(item));
        f.getAnnotationMap().put(Field.PHYSICAL_TABLE, Annotation.create(Field.PHYSICAL_TABLE, null, p));
    }

    /** A native query that lists no params takes them from the entity of its table, which it says by the new name. */
    private static void nameQueries(ECoreModel model) {
        List<Method> methods = new ArrayList<Method>();
        if (model.getRepositoryModels() != null) {
            for (Repository r : model.getRepositoryModels().getOrgItems().getItemList())
                methods.addAll(r.getOrgItems().getItemList());
        }
        if (model.getPortModels() != null) {
            for (Port p : model.getPortModels().getOrgItems().getItemList())
                methods.addAll(p.getOrgItems().getItemList());
        }
        for (Method m : methods) {
            if (m.getQueryInfo() != null) m.getQueryInfo().tablesNamed(model.getEntityModels());
        }
    }

    /** The words abbreviated, or null with the ones missing said. {@code by}: how the DSL gives the name instead. */
    private List<String> abbreviated(List<String> words, String place, String by) {
        List<String> missing = new ArrayList<String>();
        List<String> name = dictionary.abbreviate(words, missing);
        if (missing.isEmpty()) return name;
        unknown.addAll(missing);
        if (!"snake".equals(unknownWord)) {
            boolean one = missing.size() == 1;
            String then = "fail".equals(unknownWord)
                    ? " - add " + (one ? "it" : "them") + " under words:"
                            + (by == null ? "" : ", or give the name with " + by)
                    : " - the name stays as it is without the dictionary";
            say(place + ": '" + String.join("', '", missing) + "' " + (one ? "is" : "are") + " not in " + file + then);
        }
        return null;
    }

    /** What stops the build, or with unknownWord = 'warn' and 'snake' is only said. */
    private void say(String message) {
        if ("fail".equals(unknownWord)) ModelCheck.fail(message);
        else if (said.add(message)) ConsoleLog.storeLog("DSL_WARN", message);
    }

    private void sayKey(String place, Entity target) {
        String message = place + ": " + nameOf(target) + " has no single key that is a value, so the columns of the"
                + " relation keep the names JPA gives them - the field's and each key column's";
        if (said.add(message)) ConsoleLog.storeLog("DSL_WARN", message);
    }

    /** A column the dictionary does not name: as the DSL gives it, or as it would be without the dictionary. */
    private void keep(Field f, String name) {
        given.add(f);
        column(f, upper ? cased(name) : name);
    }

    /** Writes the column into the model, as @column says it. */
    private void column(Field f, String name) {
        Map<String, Annotation> map = f.getAnnotationMap();
        map.put("column", Annotation.create("column", name));
        String physical = Field.PHYSICAL_COLUMN;
        if (isValue(f)) map.put(physical, Annotation.create(physical, name));
    }

    // ---- after the references are shaped ----------------------------------------------

    /** A column of an entity's table: the field, as the model names it, and what the column was. */
    private static final class Mapped {
        final String path;
        final Field field;
        final String name;
        final List<String> before;

        Mapped(String path, Field field, String name, List<String> before) {
            this.path = path;
            this.field = field;
            this.name = name;
            this.before = before == null ? Collections.<String>emptyList() : before;
        }
    }

    /**
     * Once the model has every column it will have - the identities of references, the blind indexes: two names
     * that became one and names a database does not take are refused, and the columns of an @Index become the ones
     * the table has now.
     */
    public void settle(List<ECoreModel> models) {
        Map<String, String> tables = new HashMap<String, String>();
        for (ECoreModel model : relational(models)) {
            String at = "[" + model.getInternalDomainName() + "] ";
            for (Entity e : entitiesOf(model)) for (Field f : fieldsOf(e)) derived(e, f);
            for (Entity e : entitiesOf(model)) {
                if (embeddable(e) || frame(e)) continue;
                List<Mapped> columns = columnsOf(e);
                Map<String, Mapped> byName = new HashMap<String, Mapped>();
                for (Mapped m : columns) {
                    for (String b : m.before) add(columnsBefore, m.name, b);
                    Mapped had = byName.put(m.name.toLowerCase(Locale.ROOT), m);
                    if (had != null && !(given.contains(had.field) && given.contains(m.field))) {
                        ModelCheck.fail(at + nameOf(e) + "." + had.path + " and " + nameOf(e) + "." + m.path
                                + " are both the column " + m.name + " - name one of them with @column, or, for a"
                                + " relation and the field that holds its key, write @joinBy on the relation");
                    }
                    if (!given.contains(m.field)) fits(at + nameOf(e) + "." + m.path, m.name, "@column", model);
                }
                index(e, columns);
                if (!hasTable(e)) continue;
                // A schema, and a domain with a database of its own (ddl.separate), has its own tables.
                String schema = e.getMetaInfo().getMetaAnnotationValue("schema");
                String space = ("true".equalsIgnoreCase(model.getConfig("ddl.separate", "")) ? at : "")
                        + (schema == null ? model.getConfig("tableSchema", "") : schema) + ".";
                table(tables, space, model, e, nameOf(e), model.getConfig("table.prefix", "") + e.getTableName());
                for (Field f : fieldsOf(e)) {
                    Annotation apart = f.getAnnotation(Field.PHYSICAL_TABLE);
                    if (apart == null) continue;
                    String name = apart.getProperties().getProperty("name");
                    table(tables, space, model, f, nameOf(e) + "." + f.getName(), name);
                }
            }
        }
    }

    /** Two entities on one table are said where the dictionary made one of the names, and a name too long. */
    private void table(
            Map<String, String> tables, String space, ECoreModel model, Object of, String path, String table) {
        String at = "[" + model.getInternalDomainName() + "] ";
        String had = tables.put((space + table).toLowerCase(Locale.ROOT), at + path);
        if (given.contains(of)) return;
        if (had != null) {
            ModelCheck.fail(at + path + " and " + (had.startsWith(at) ? had.substring(at.length()) : had)
                    + " are both the table " + table + " - name one of them with @table");
        }
        fits(at + path, table, "@table", model);
    }

    /** A name longer than a database of the domain takes; where the build names none, than any of the four does. */
    private static void fits(String place, String name, String by, ECoreModel model) {
        List<Database> of;
        try {
            of = DdlConfig.forDomain(DdlConfig.global(), model::getConfig).databases;
        } catch (IllegalArgumentException e) {
            // Said where the DDL is written.
            return;
        }
        for (Database db : of.isEmpty() ? Arrays.asList(Database.values()) : of) {
            if (name.length() <= db.nameLimit()) continue;
            ModelCheck.fail(place + ": " + name + " is " + name.length() + " characters, and " + db.title + " takes "
                    + db.nameLimit() + " - shorten an abbreviation, or give the name with " + by
                    + (of.isEmpty() ? "; if the project does not use it, name its databases in ddl { }" : ""));
            return;
        }
    }

    /**
     * A field the generator added after the names were given: the identity of a reference, in the relation's
     * column, or the blind index of an encrypted field, named after that field's column.
     */
    private void derived(Entity e, Field f) {
        if (given.contains(f) || before.containsKey(f) || f.getAnnotation("db") == null) return;
        if (upper) f.getAnnotationMap().put("db", Annotation.create("db", cased(explicit(f))));
        String relation = f.getAnnotationValue("idof");
        for (Field x : fieldsOf(e)) {
            if (!x.getName().equals(relation)) continue;
            before.put(f, before.get(x));
            if (given.contains(x)) given.add(f);
        }
    }

    /** The columns of the entity's own table, those of the plain @abstract classes above it included. */
    private List<Mapped> columnsOf(Entity e) {
        List<Mapped> out = new ArrayList<Mapped>();
        for (Field f : inItsTable(e)) {
            if (f.getTypeInfo() == null || f.getTypeInfo().isList() || unmapped(f)) continue;
            Entity target = entityOf(f);
            if (target == null) {
                out.add(new Mapped(f.getName(), f, columnOf(f), before.get(f)));
            } else if (embeddable(target)) {
                for (ValuePart p : ValuePart.of(target, entities::get)) if (isValue(p.field)) out.add(part(f, p));
            } else if (holdsKey(f) && explicit(f) != null) {
                out.add(new Mapped(f.getName(), f, explicit(f), before.get(f)));
            }
        }
        return out;
    }

    /** One column of an embedded value: its own, or behind the relation's prefix. */
    private Mapped part(Field f, ValuePart part) {
        Field p = part.field;
        String path = f.getName() + "." + part.path;
        String now = part.prefixed(prefixOf(f));
        if (now == null) return new Mapped(path, p, columnOf(p), before.get(p));
        // The prefixes it had: this relation's, and those of the values inside on the way to it.
        StringBuilder was = new StringBuilder();
        if (prefixes.get(f) != null) was.append(prefixes.get(f)).append('_');
        for (Field inside : part.through) {
            if (prefixes.get(inside) != null) was.append(prefixes.get(inside)).append('_');
        }
        was.append(StringUtils.camelToSnake(p.getName()));
        return new Mapped(path, p, now, Collections.singletonList(was.toString()));
    }

    private List<Field> inItsTable(Entity e) {
        Map<String, Field> out = new LinkedHashMap<String, Field>();
        Set<String> seen = new HashSet<String>();
        Entity at = e;
        do {
            for (Field f : fieldsOf(at)) if (!out.containsKey(f.getName())) out.put(f.getName(), f);
            String parent = at.getMetaInfo().getMetaAnnotationValue("extend");
            at = parent == null ? null : entities.get(parent.trim());
        } while (at != null && frame(at) && seen.add(nameOf(at)));
        return new ArrayList<Field>(out.values());
    }

    /** An @Index says its columns by the fields, or as the table would have them without the dictionary. */
    private static void index(Entity e, List<Mapped> columns) {
        Annotation index = e.getMetaInfo().getMetaAnnotation("index");
        if (index == null) return;
        Map<String, String> now = new HashMap<String, String>();
        for (Mapped m : columns) for (String b : m.before) now.put(b.toLowerCase(Locale.ROOT), m.name);
        for (Mapped m : columns) now.put(m.path.toLowerCase(Locale.ROOT), m.name);
        for (Mapped m : columns) now.put(m.name.toLowerCase(Locale.ROOT), m.name);
        for (Annotation one : index.getSiblings()) {
            String list =
                    one.getProperties() == null ? null : one.getProperties().getProperty("columnList");
            if (list == null) continue;
            Matcher name = IDENTIFIER.matcher(list);
            StringBuffer sb = new StringBuffer();
            while (name.find()) {
                String to = now.get(name.group().toLowerCase(Locale.ROOT));
                name.appendReplacement(sb, Matcher.quoteReplacement(to == null ? name.group() : to));
            }
            one.getProperties().setProperty("columnList", name.appendTail(sb).toString());
        }
    }

    /**
     * What a migration history still calls by the names of before the dictionary, a table each:
     * {@code policy_quote -> pl_quot (quote_id -> quot_id, ...)}. Empty when it has the names of the model.
     */
    public List<String> renamed(Schema state, Schema model) {
        List<String> out = new ArrayList<String>();
        for (Table t : model.tables()) {
            String schema = t.name.substring(0, t.name.lastIndexOf('.') + 1);
            Table had = state.table(t.name);
            for (String b : before(tablesBefore, t.name.substring(schema.length()))) {
                if (had == null && model.table(schema + b) == null) had = state.table(schema + b);
            }
            if (had == null) continue;
            List<String> columns = new ArrayList<String>();
            for (Column c : t.columns()) {
                for (String b : before(columnsBefore, c.name)) {
                    if (had.column(c.name) != null || had.column(b) == null || t.column(b) != null) continue;
                    columns.add(b + " -> " + c.name);
                    break;
                }
            }
            if (had.name.equals(t.name) && columns.isEmpty()) continue;
            out.add((had.name.equals(t.name) ? t.name : had.name + " -> " + t.name)
                    + (columns.isEmpty() ? "" : " (" + String.join(", ", columns) + ")"));
        }
        return out;
    }

    private static void add(Map<String, Set<String>> to, String name, String before) {
        String now = name.toLowerCase(Locale.ROOT);
        if (now.equals(before.toLowerCase(Locale.ROOT))) return;
        if (!to.containsKey(now)) to.put(now, new LinkedHashSet<String>());
        to.get(now).add(before.toLowerCase(Locale.ROOT));
    }

    private static Set<String> before(Map<String, Set<String>> names, String name) {
        Set<String> of = names.get(name);
        return of == null ? Collections.<String>emptySet() : of;
    }

    // ---- the model --------------------------------------------------------------------

    private String cased(String name) {
        return upper ? name.toUpperCase(Locale.ROOT) : name.toLowerCase(Locale.ROOT);
    }

    /** Spring Boot's name of a property's column, which a field without @Column has. */
    private static String spring(String name) {
        return MyBatisSql.springName(name).toLowerCase(Locale.ROOT);
    }

    /** The column a value was given. */
    private static String columnOf(Field f) {
        return explicit(f) != null ? explicit(f) : f.getDbColumnName();
    }

    private static String explicit(Field f) {
        String name = f.getAnnotationValue(EntityAnnotation.COLUMN_NAME);
        return name == null || name.trim().isEmpty() ? null : name.trim();
    }

    /** The name and the key's column behind it, what both say written once: PRDT and PRDT_CD are PRDT_CD. */
    private static String behind(List<String> name, String keyColumn) {
        List<String> key = Arrays.asList(keyColumn.toUpperCase(Locale.ROOT).split("_"));
        int same = Math.min(name.size(), key.size());
        while (same > 0 && !name.subList(name.size() - same, name.size()).equals(key.subList(0, same))) same--;
        List<String> out = new ArrayList<String>(name);
        out.addAll(key.subList(same, key.size()));
        return String.join("_", out);
    }

    private static List<Entity> entitiesOf(ECoreModel model) {
        List<Entity> out = new ArrayList<Entity>();
        if (model.getEntityModels() == null) return out;
        ModelComponentItems<Entity> all = model.getEntityModels().getItems();
        for (int i = 0; i < all.size(); i++) out.add(all.get(i));
        return out;
    }

    private static List<Field> fieldsOf(Entity e) {
        List<Field> out = new ArrayList<Field>();
        ModelComponentItems<Field> all = e.getItems();
        for (int i = 0; i < all.size(); i++) out.add(all.get(i));
        return out;
    }

    private static String nameOf(Entity e) {
        return e.getIdentity().getName();
    }

    private String place(Entity e, Field f) {
        return "[" + domains.get(e) + "] " + nameOf(e) + "." + f.getName();
    }

    /** A field with no column: computed, or left out of the entity. */
    private static boolean unmapped(Field f) {
        return f.hasAnnotation("transient", "formula", "disable");
    }

    /** A value in a column: neither a relation, an embedded value nor a list of codes. */
    private boolean isValue(Field f) {
        TypeInfo type = f.getTypeInfo();
        return type != null
                && !unmapped(f)
                && entityOf(f) == null
                && !(type.isList() && enums.contains(type.getCoreItemType()));
    }

    private Entity entityOf(Field f) {
        return f.getTypeInfo().isBaseType()
                ? null
                : entities.get(f.getTypeInfo().getCoreItemType());
    }

    /** Whether this side stores the relation, and the DSL does not say how with JPA's own annotation. */
    private static boolean holdsKey(Field f) {
        if (f.hasAnnotation("joinby", "joinfield", "embedded")) return false;
        for (String relation : new String[] {"onetoone", "onetomany", "manytomany"}) {
            Annotation a = f.getAnnotation(relation);
            if (a != null && a.getProperties() != null && a.getProperties().getProperty("mappedBy") != null)
                return false;
        }
        for (String key : f.getAnnotationMap().keySet()) {
            if (key.toLowerCase(Locale.ROOT).matches("jpa:(joincolumn|jointable)")) return false;
        }
        return true;
    }

    /** The entity's one key, a parent's included, when it is a value; null otherwise. */
    private Field keyOf(Entity e) {
        Field key = null;
        ListMap<String, Field> all = e.getAllFieldListMap();
        for (Field f : all.values()) {
            if (!f.isPrimaryKey() && !f.hasAnnotation("pk")) continue;
            if (key != null) return null;
            key = f;
        }
        return key != null && before.containsKey(key) ? key : null;
    }

    /** Whether the entity has a table: a @rollup one's rows are in its parent's. */
    private static boolean hasTable(Entity e) {
        return !embeddable(e) && !frame(e) && !e.getMetaInfo().hasMetaAnnotation("rollup");
    }

    private static boolean embeddable(Entity e) {
        return e.getMetaInfo().hasMetaAnnotation("embeddable");
    }

    /** A plain @abstract: its columns are in the table of what extends it. */
    private static boolean frame(Entity e) {
        return e.getMetaInfo().hasMetaAnnotation("abstract")
                && !"entity".equalsIgnoreCase(e.getMetaInfo().getMetaAnnotationValue("abstract"));
    }

    private static String prefixOf(Field f) {
        String prefix = f.getAnnotationValue(EntityAnnotation.EMBEDDED_PREFIX);
        return prefix == null || prefix.trim().isEmpty() ? null : prefix.trim();
    }

    /** The field's type as the DSL writes it, which the dictionary's class words name; enum for an enumeration. */
    private String typeOf(Field f) {
        TypeInfo type = f.getTypeInfo();
        if (type.isList()) return NamingDictionary.typeNamed(type.getCoreItemType());
        if (enums.contains(type.getCoreItemType())) return "enum";
        for (String word : new String[] {"html", "longtext", "text"}) if (f.hasAnnotation(word)) return word;
        if (f.hasAnnotation("lob")) return type.isStringType() ? "clob" : "blob";
        if (type.isStringType() && "json".equals(f.getAnnotationValue("columndef"))) return "json";
        return NamingDictionary.typeNamed(type.getBaseTypeName());
    }
}
